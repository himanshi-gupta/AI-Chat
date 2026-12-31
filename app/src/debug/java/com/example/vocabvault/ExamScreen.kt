package com.example.vocabvault

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal val examTab = TabItem("Exam", "📝")

@Composable
internal fun ExamScreen(vm: ExamViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    val state by vm.state.collectAsState()
    val judge by vm.judge.collectAsState()
    var showJudge by rememberSaveable { mutableStateOf(false) }
    var label by rememberSaveable { mutableStateOf("Baseline") }
    var k by rememberSaveable { mutableIntStateOf(5) }
    var extra by rememberSaveable { mutableStateOf(false) }
    var samples by rememberSaveable { mutableStateOf(false) }
    val total = if (extra) examCases.size + extraCases.size else examCases.size
    val history = state.history.filter { it.total == total }
    val error = MaterialTheme.colorScheme.error
    Column(Modifier.fillMaxSize().imePadding()) {
        Surface(tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("📝 Exam", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                TextButton(onClick = { samples = true }) { Text("10 sample notes") }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Tab(!showJudge, { showJudge = false }, Modifier.weight(1f), text = { Text("Exam") })
            Tab(showJudge, { showJudge = true }, Modifier.weight(1f), text = { Text("Judge") })
        }
        if (showJudge) JudgePanel(vm, judge, state.busy)
        else Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Tests Ask with sample notes only. Gemini needs internet. Allow a few minutes.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(label, { label = it.take(36) }, Modifier.fillMaxWidth(),
                enabled = !state.busy, singleLine = true, label = { Text("Run label") })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Top notes (k)", Modifier.weight(1f))
                listOf(1, 3, 5).forEach { n ->
                    FilterChip(k == n, { k = n }, { Text("$n") }, enabled = !state.busy)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Include 5 extra questions", Modifier.weight(1f))
                Switch(extra, { extra = it }, enabled = !state.busy)
            }
            if (state.busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (state.position == 0) "Indexing sample notes…"
                        else "Question ${state.position} of ${state.total}", Modifier.weight(1f))
                    TextButton(onClick = vm::stop) { Text("Stop") }
                }
                LinearProgressIndicator(progress = { state.position.toFloat() / state.total }, Modifier.fillMaxWidth())
            } else Button(enabled = !judge.busy, onClick = { vm.run(label, k, extra) }, modifier = Modifier.fillMaxWidth()) {
                Text("Run exam · $total questions")
            }
            state.error?.let { Text(it, color = error) }
            if (state.marks.isNotEmpty() && state.total == total) {
                val rows = state.marks
                val broken = regressions(rows, history.dropLast(1).lastOrNull()?.passed.orEmpty())
                if (broken.isNotEmpty()) {
                    Text("Passed last time, fails now", color = error, fontWeight = FontWeight.Bold)
                    broken.forEach { Text("• " + it.case.question, color = error) }
                }
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(history.last().label, fontWeight = FontWeight.Bold)
                        Text("${rows.count { it.failure == null }} / $total", style = MaterialTheme.typography.headlineLarge)
                        Text("Median · ${medianTime(rows)} ms per question")
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rows.groupBy { it.case.kind }.forEach { (kind, group) ->
                                val n = group.count { it.failure == null }
                                Surface(shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.padding(top = 10.dp),
                                    color = if (n < group.size) Color(0xFFFFE0A3) else Color(0xFFCEF1DC),
                                    contentColor = Color(0xFF242424)) {
                                    Text("${kind.label}  $n/${group.size}", Modifier.padding(8.dp),
                                        style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
            if (history.isNotEmpty()) HistoryGraph(history)
            if (state.total == total && state.marks.isNotEmpty()) {
                val failed = state.marks.filter { it.failure != null }
                Text("Failed questions · ${failed.size}", fontWeight = FontWeight.Bold)
                failed.forEach { Review(it) }
                var show by remember(state.marks) { mutableStateOf(false) }
                TextButton(onClick = { show = !show }) { Text(if (show) "Hide passes" else "Review passes") }
                if (show) state.marks.filter { it.failure == null }.forEach { Review(it) }
            }
        }
    }
    if (samples) AlertDialog(onDismissRequest = { samples = false }, title = { Text("Exam notebook") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            examNotes.forEach {
                Text(it.title, fontWeight = FontWeight.Bold)
                Text(it.text, Modifier.padding(bottom = 10.dp))
            }
        } }, confirmButton = { TextButton(onClick = { samples = false }) { Text("Close") } })
}

@Composable
private fun Review(mark: Mark) {
    var open by remember(mark) { mutableStateOf(false) }
    OutlinedCard(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(mark.case.question, fontWeight = FontWeight.Bold)
            mark.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text(mark.reply, maxLines = if (open) Int.MAX_VALUE else 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (open) {
                mark.evidence.forEach { Text(it, color = MaterialTheme.colorScheme.primary) }
                Text("${mark.case.kind.label} · ${mark.ms} ms")
            }
        }
    }
}

@Composable
private fun HistoryGraph(history: List<ExamRecord>) {
    val color = MaterialTheme.colorScheme.primary
    val scroll = rememberScrollState()
    LaunchedEffect(history.size, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Text("History · ${history.first().total} questions", fontWeight = FontWeight.Bold)
    Column(Modifier.horizontalScroll(scroll)) {
        Canvas(Modifier.width((112 * history.size).dp).height(64.dp).padding(vertical = 6.dp)) {
            val points = history.mapIndexed { i, row ->
                Offset(size.width * (i + .5f) / history.size, size.height * (1f - row.passed.size.toFloat() / row.total))
            }
            points.zipWithNext().forEach { (a, b) -> drawLine(color, a, b, 2.dp.toPx()) }
            points.forEach { drawCircle(color, 4.dp.toPx(), it) }
        }
        Row {
            history.forEach { row ->
                Column(Modifier.width(112.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${row.passed.size}/${row.total} · ${row.median} ms", style = MaterialTheme.typography.labelSmall)
                    Text(row.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
