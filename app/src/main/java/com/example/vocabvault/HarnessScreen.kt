package com.example.vocabvault

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun HarnessScreen(onSetup: () -> Unit, vm: LocalLlmViewModel = viewModel(),
                          setup: ModelSetupViewModel = viewModel()) {
    val library by setup.state.collectAsState()
    val state by vm.harness.collectAsState()
    val bench by vm.bench.collectAsState()
    val chat by vm.uiState.collectAsState()
    val running = state.progress != null
    val busy = bench.progress != null || chat.isStreaming || chat.loadState is ModelLoadState.Loading
    val view = LocalView.current
    DisposableEffect(view, running) {
        val previous = view.keepScreenOn
        if (running) view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    LaunchedEffect(setup) { setup.rescan() }
    var files by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var cloud by rememberSaveable { mutableStateOf(false) }
    var runs by rememberSaveable { mutableIntStateOf(5) }
    var history by rememberSaveable { mutableIntStateOf(0) }
    val chosen = library.installed.filter { file ->
        files?.contains(file.path) ?: (file == library.installed.firstOrNull())
    }
    Column {
        Surface(Modifier.fillMaxWidth(), tonalElevation = 2.dp) {
            Row(Modifier.height(44.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("⏱️ Inference Harness", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!running) {
                val tasks by vm.tasks.collectAsState()
                val enabled = tasks.filter { it.enabled }
                var expanded by remember { mutableStateOf(false) }
                var editing by remember { mutableStateOf(false) }
                var help by remember { mutableStateOf(false) }
                var confirm by remember { mutableStateOf(false) }
                val requests = enabled.size * (runs + 1)
                fun launchRun() {
                    history = 0
                    vm.runHarness(chosen, cloud, runs)
                }
                val labels = chosen.map { it.modelTitle() } + if (cloud) listOf("Gemini Cloud") else emptyList()
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val width = maxWidth
                    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(labels.take(2).joinToString().ifEmpty { "Select models" } +
                            if (labels.size > 2) " +${labels.size - 2}" else "", Modifier.weight(1f))
                        Chevron(if (expanded) 180f else 0f, Modifier.size(16.dp))
                    }
                    DropdownMenu(expanded, onDismissRequest = { expanded = false }, modifier = Modifier.width(width)) {
                        Text("On device", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelLarge)
                        library.installed.forEach { file ->
                            EngineOption(file.modelTitle(), file in chosen) { checked ->
                                files = (if (checked) chosen + file else chosen - file).map { it.path }
                            }
                        }
                        if (library.installed.isEmpty()) TextButton(onClick = onSetup) { Text("Download a device model") }
                        HorizontalDivider()
                        EngineOption("Cloud · $CLOUD_MODEL", cloud) { cloud = it }
                        TextButton(onClick = { expanded = false }, modifier = Modifier.align(Alignment.End)) { Text("Done") }
                    }
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(enabled.joinToString(" · ") { it.name }, Modifier.weight(1f), maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { editing = true }) { Text("Edit tasks") }
                    }
                    if (editing) TaskEditor(tasks, { editing = false }) { vm.saveTasks(it); editing = false }
                    if (help) AlertDialog(onDismissRequest = { help = false }, title = { Text("How to read the results") },
                        text = { Text("Each model runs one extra practice request per task. This warm-up is excluded from results. Replies are capped at $REPLY_LIMIT tokens.\n\nFirst text measures the wait for the first visible response. Median is the middle time. P90 shows the slower end. With 3 or 5 successful runs it is the longest wait.\n\nTotal and speed are medians. Speed estimates one token per four characters after the first chunk. A dash means no measurement. Errors count failed measured requests. Bold highlights the best medians.\n\nCloud requests per experiment: $requests including warm-ups.") },
                        confirmButton = { TextButton(onClick = { help = false }) { Text("Got it") } })
                    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Run with Gemini?") },
                        text = { Text("All selected prompts, including custom text, will be sent to Gemini. These $requests requests may use paid quota.") },
                        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
                        confirmButton = { Button(onClick = { confirm = false; launchRun() }) { Text("Run") } })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Runs per task")
                        IconButton(onClick = { help = true }, modifier = Modifier.semantics { contentDescription = "About harness metrics" }) {
                            Text("ⓘ", style = MaterialTheme.typography.titleLarge)
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(enabled = runs > 3, onClick = { runs-- }) { Text("−") }
                        Text("$runs", fontWeight = FontWeight.Bold)
                        TextButton(enabled = runs < 10, onClick = { runs++ }) { Text("+") }
                    }
                }
                if (busy) Text("Wait for Chat or Model Bench to finish.")
                val clears = chosen.isNotEmpty() && chat.loadState is ModelLoadState.Loaded
                Button(enabled = !busy && (chosen.isNotEmpty() || cloud), modifier = Modifier.fillMaxWidth(),
                    onClick = { if (cloud) confirm = true else launchRun() }) {
                    Text(if (clears) "Clear chat and run harness" else "Run harness")
                }
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(state.progress.orEmpty())
                OutlinedButton(onClick = vm::stopHarness, modifier = Modifier.fillMaxWidth()) { Text("Stop") }
            }
            val session = state.sessions.getOrNull(history) ?: return@Column
            if (state.sessions.size > 1 && !running) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = history < state.sessions.lastIndex, onClick = { history++ }) { Text("Older") }
                    Text(if (history == 0) "Latest" else "$history back", Modifier.weight(1f))
                    TextButton(enabled = history > 0, onClick = { history-- }) { Text("Newer") }
                }
            }
            key(session.id) { HarnessReport(session) }
        }
    }
}

@Composable
private fun EngineOption(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = change)
        .heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null)
        Text(label, Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun HarnessReport(session: HarnessSession) {
    val reports = session.reports.values.toList()
    val samples = reports.flatMap { it.samples }
    val networks = samples.map { it.network }.distinct()
    Text((listOf(session.status) + networks).joinToString(" · "), fontWeight = FontWeight.Bold)
    if (networks.size > 1 || "Changed" in networks) Text("Network changed. Repeat on one network for a fair comparison.")
    if (samples.any { (it.thermal ?: 0) >= 2 }) Text("Moderate or higher heat recorded. Let the phone cool before comparing.",
        color = MaterialTheme.colorScheme.error)
    if (reports.isEmpty()) return
    var tab by remember { mutableIntStateOf(0) }
    val task = session.tasks.getOrNull(tab - 1)
    SecondaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
        (listOf("Overview") + session.tasks.map { it.name }).forEachIndexed { i, label ->
            Tab(selected = i == tab, onClick = { tab = i }, text = { Text(label) })
        }
    }
    reports.filter { it.failure != null }.forEach { Text("${it.engine} · Setup failed (${it.failure})") }
    val stats = reports.map { report ->
        TaskStats(report.engine, report.samples.filter { it.task == task?.name })
    }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp).horizontalScroll(rememberScrollState())) {
            ComparisonRow("Model", reports.map { it.engine }, header = true)
            HorizontalDivider()
            if (task == null) {
                ComparisonRow("Cold start", reports.map { "${it.prepareMs} ms" })
                session.tasks.forEach { item ->
                    val times = reports.map { report ->
                        TaskStats(report.engine, report.samples.filter { it.task == item.name }).total
                    }
                    ComparisonRow(item.name, times.map { it?.let { ms -> "$ms ms" } }, times)
                }
                ComparisonRow("Errors", reports.map { r -> "${r.samples.count { it.error != null }}/${r.samples.size}" })
            } else {
                val first = stats.map { it.first }
                val total = stats.map { it.total }
                ComparisonRow("First · median", first.map { it?.let { ms -> "$ms ms" } }, first)
                ComparisonRow("First · p90", stats.map { it.p90?.let { ms -> "$ms ms" } })
                ComparisonRow("≈ tokens/s", stats.map { it.speed?.rate() }, stats.map { it.speed?.unaryMinus() })
                ComparisonRow("Total · median", total.map { it?.let { ms -> "$ms ms" } }, total)
                ComparisonRow("Errors", stats.map { it.errors })
            }
        }
    }
    if (task == null) Text("Task times show median completion.", style = MaterialTheme.typography.bodySmall)
    else key(task) { ReviewAnswers(task, reports) }
    if (samples.isNotEmpty() || reports.any { it.failure != null }) CsvActions(reports)
}

@Composable
private fun ComparisonRow(label: String, values: List<String?>, ranks: List<Number?> = emptyList(), header: Boolean = false) {
    val best = ranks.mapNotNull { it?.toDouble() }.minOrNull()
    Row(Modifier.padding(vertical = 7.dp)) {
        Text(label, Modifier.width(106.dp), style = MaterialTheme.typography.labelMedium)
        values.forEachIndexed { i, value ->
            val highlight = best != null && ranks[i]?.toDouble() == best
            Text(value ?: "—", Modifier.width(104.dp).padding(end = 4.dp), style = MaterialTheme.typography.bodySmall,
                fontWeight = if (highlight || header) FontWeight.Bold else FontWeight.Normal,
                color = if (highlight) MaterialTheme.colorScheme.primary else LocalContentColor.current)
        }
    }
}

@Composable
private fun ReviewAnswers(task: HarnessTask, reports: List<EngineReport>) {
    var expanded by remember { mutableStateOf(false) }
    var run by remember { mutableIntStateOf(1) }
    val count = reports.maxOf { r -> r.samples.count { it.task == task.name } }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide answers" else "Review answers")
        Chevron(if (expanded) 180f else 0f, Modifier.padding(start = 8.dp).size(22.dp))
    }
    if (!expanded) return
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Prompt", fontWeight = FontWeight.Bold)
            SelectionContainer { Text(task.prompt, style = MaterialTheme.typography.bodyMedium) }
        }
    }
    if (count == 0) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(enabled = run > 1, onClick = { run-- },
            modifier = Modifier.semantics { contentDescription = "Previous run" }) {
            Chevron(90f, Modifier.size(24.dp))
        }
        Text("Run $run of $count", Modifier.weight(1f), textAlign = TextAlign.Center)
        IconButton(enabled = run < count, onClick = { run++ },
            modifier = Modifier.semantics { contentDescription = "Next run" }) {
            Chevron(-90f, Modifier.size(24.dp))
        }
    }
    reports.forEach { report ->
        val sample = report.samples.find { it.task == task.name && it.run == run }
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(report.engine, fontWeight = FontWeight.Bold)
                if (sample == null) Text(report.failure ?: "No result for this run")
                else {
                    sample.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (sample.answer.isNotEmpty()) SelectionContainer { Text(sample.answer) }
                }
            }
        }
    }
}

@Composable
internal fun Chevron(angle: Float, modifier: Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.rotate(angle)) {
        val tip = Offset(size.width * .5f, size.height * .7f)
        for (x in listOf(.14f, .86f)) {
            drawLine(color, Offset(size.width * x, size.height * .32f), tip,
                strokeWidth = size.width * .115f, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun CsvActions(reports: List<EngineReport>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        OutlinedButton(onClick = {
            context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("Inference results", reports.toCsv()))
        }) { Text("Copy CSV") }
        Button(onClick = {
            scope.launch {
                try {
                    val file = withContext(Dispatchers.IO) {
                        File.createTempFile("inference-", ".csv", context.cacheDir).apply { writeText(reports.toCsv()) }
                    }
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, "Share CSV"))
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.makeText(context, "Could not share CSV. Try Copy CSV.", Toast.LENGTH_SHORT).show()
                }
            }
        }) { Text("Share CSV") }
    }
}
