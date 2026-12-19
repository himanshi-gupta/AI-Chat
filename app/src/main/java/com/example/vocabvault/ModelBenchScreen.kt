package com.example.vocabvault

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale

private fun Double.fmt() = String.format(Locale.US, "%.1f", this)

@Composable
fun ModelBenchScreen(vm: LocalLlmViewModel = viewModel()) {
    val state by vm.bench.collectAsState()
    val chat by vm.uiState.collectAsState()
    val context = LocalContext.current
    val harness by vm.harness.collectAsState()
    val idle = state.progress == null
    val loaded = chat.loadState is ModelLoadState.Loaded
    LaunchedEffect(vm) { vm.refreshModels() }

    Column(Modifier.fillMaxSize()) {
        Surface(Modifier.fillMaxWidth(), tonalElevation = 2.dp) {
            Row(Modifier.height(44.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("📊 Model Bench", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("${probes.size} questions once each · 3 speed runs per model", style = MaterialTheme.typography.bodySmall)
            if (state.files.isNotEmpty()) Column {
                state.files.forEach { model ->
                    val checked = model in state.selected
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(checked, enabled = idle, role = Role.Checkbox) { vm.toggleModel(model) }
                            .heightIn(min = 42.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked, null, enabled = idle)
                        Text(model.file.modelTitle(), Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium)
                        Text("${(model.bytes / 1e6).fmt()} MB", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (state.files.size < 2) {
                ElevatedCard {
                    Column(Modifier.padding(14.dp)) {
                        Text(if (state.files.isEmpty()) "Add a model to get started" else "Run one model now or add a second to compare.")
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text("adb push model-b.litertlm /sdcard/Android/data/${context.packageName}/files/",
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
            if (idle) {
                val busy = harness.progress != null || chat.isStreaming || chat.loadState is ModelLoadState.Loading
                if (busy) Text("Wait for Chat or Harness to finish.")
                else if (loaded) Text("Running the bench unloads the chat model and clears the current on-device conversation.")
                Button(onClick = vm::runBench, enabled = !busy && state.selected.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()) {
                    Text(if (loaded) "Clear chat and run bench" else "Run bench")
                }
            } else {
                Text(state.progress.orEmpty(), fontWeight = FontWeight.Bold)
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.started != 0L) {
                    OutlinedButton(onClick = vm::stopBench) { Text("Stop benchmark") }
                    BenchProgress(state)
                }
            }
            state.vitals?.let { VitalsPanel(it, idle) }
            state.errors.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.results.isNotEmpty()) BenchTable(state.results, state.errors)
        }
    }
}

private data class Metric(val label: String, val unit: String, val higherWins: Boolean,
                          val value: (BenchResult) -> Double?)

private val metrics = listOf(
    Metric("File", " MB", false) { it.model.bytes / 1e6 },
    Metric("Load", " s", false) { it.loadMs / 1000.0 },
    Metric("PSS change", " MiB", false) { it.pssKb / 1024.0 },
    Metric("Passed", "/${probes.size}", true) { it.passed.toDouble() },
    Metric("Speed", " tok/s", true) { it.speed }
)

@Composable
private fun BenchTable(results: List<BenchResult>, errors: List<String>) {
    val context = LocalContext.current
    val rows = mutableListOf(
        listOf("Model") + results.map { it.model.file.name },
        listOf("Backend") + results.map { it.backend },
        listOf("Run errors") + results.map { it.failures.size.toString() }
    )
    val winners = mutableSetOf<Pair<Int, Int>>()
    metrics.forEach { metric ->
        val values = results.map(metric.value)
        val valid = values.filterNotNull()
        val best = if (metric.higherWins) valid.maxOrNull() else valid.minOrNull()
        rows += listOf(metric.label) + values.mapIndexed { index, value ->
            if (value == null) "—" else {
                if (valid.distinct().size > 1 && value == best) winners.add(rows.size to index + 1)
                (if (metric.label == "Passed") value.toInt().toString() else value.fmt()) + metric.unit
            }
        }
    }
    val small = results.first()
    val large = results.last()
    val summary = if (large.model.bytes > small.model.bytes) {
        val percent = (100.0 * small.model.bytes / large.model.bytes).fmt()
        "The smallest model passed ${small.passed}/${probes.size} questions at $percent% of the largest file size."
    } else null
    // Keep full filenames and units in the clipboard report, but share units across columns here.
    val displayRows = rows.map { it.toMutableList() }
    results.forEachIndexed { i, result ->
        displayRows[0][i + 1] = result.model.file.modelTitle()
    }
    metrics.forEachIndexed { i, metric ->
        if (metric.unit.startsWith(" ")) {
            val row = displayRows[i + 3]
            row[0] = "${metric.label} (${metric.unit.trim()})"
            for (c in 1 until row.size) row[c] = row[c].removeSuffix(metric.unit)
        }
    }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Results", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = {
                val report = rows.joinToString("\n") { it.joinToString("\t") } + (summary?.let { "\n$it" } ?: "")
                val issues = errors + results.flatMap { result ->
                    (result.failures + listOfNotNull(result.fallbackReason)).map { "${result.model.file.name} · $it" }
                }
                val fullReport = (listOf(report) + issues).joinToString("\n")
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Model Bench", fullReport))
                Toast.makeText(context, "Results copied", Toast.LENGTH_SHORT).show()
            }) { Text("Copy results") }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(bottom = 6.dp)) {
            val labelWidth = 110.dp
            val modelWidth = maxOf(92.dp, (maxWidth - labelWidth) / results.size)
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                displayRows.forEachIndexed { r, row ->
                    if (r == 2 && results.all { it.failures.isEmpty() }) return@forEachIndexed
                    if (r > 0) HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        row.forEachIndexed { c, text ->
                            val reason = if (r == 0 && c > 0) results[c - 1].fallbackReason else null
                            if (reason != null) {
                                BackendInfo(text, reason, Modifier.width(modelWidth))
                            } else {
                                val win = r to c in winners
                                Text(
                                    text = text,
                                    modifier = Modifier.width(if (c == 0) labelWidth else modelWidth)
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = if (c == 0) TextAlign.Start else TextAlign.End,
                                    fontWeight = if (win || r == 0) FontWeight.Bold else FontWeight.Normal,
                                    color = if (win) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    summary?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    Column {
        results.forEach { result ->
            var expanded by remember(result) { mutableStateOf(false) }
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                Text(result.model.file.modelTitle(), Modifier.weight(1f))
                Text(if (expanded) "Hide details" else "Review answers")
            }
            if (expanded) {
                result.failures.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                result.answers.forEachIndexed { i, answer -> ReviewAnswer(probes[i], answer) }
            }
        }
    }
}

@Composable
private fun BackendInfo(name: String, reason: String, modifier: Modifier) {
    var open by remember(name) { mutableStateOf(false) }
    Column(
        modifier.clickable(role = Role.Button, onClickLabel = "Show backend details") { open = true }
            .padding(6.dp),
        horizontalAlignment = Alignment.End
    ) {
        Text("ⓘ", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        Text(name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End)
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(name) },
        text = { Text(reason) },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } }
    )
}

@Composable
private fun ReviewAnswer(probe: Probe, answer: String) {
    val correct = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f)
        Color(0xFF17662D) else Color(0xFF86DB99)
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(probe.question, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val pass = probe.accepts(answer)
            if (!pass) Text("✗ $answer", Modifier.weight(1f), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            Text("✓ ${if (pass) answer else probe.expected}", Modifier.weight(1f), color = correct,
                textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
        }
    }
    HorizontalDivider()
}

@Composable
private fun BenchProgress(state: BenchState) {
    val step = state.step ?: return
    val now by produceState(android.os.SystemClock.elapsedRealtime(), state.started) {
        while (true) {
            value = android.os.SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(500)
        }
    }
    val elapsed = (now - state.started) / 1000
    val current = (now - step.started).coerceAtLeast(0) / 1000
    Text("${step.backend} · ${step.label} · ${elapsed}s total")
    if (step.question.isNotEmpty()) {
        Text("${current}s / ${step.timeoutSeconds}s · ${step.failed} run errors",
            style = MaterialTheme.typography.bodySmall)
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(step.question, fontWeight = FontWeight.Medium)
                Text(step.response.takeLast(300).ifBlank { "Waiting for text…" })
            }
        }
    }
}

@Composable
private fun VitalsPanel(sample: BenchVitals, idle: Boolean) {
    var expanded by remember { mutableStateOf(true) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(if (idle) "Last device readings" else "Live device vitals", Modifier.weight(1f),
                fontWeight = FontWeight.Bold)
            Text(if (expanded) "Hide" else "Show")
        }
        if (sample.lowMemory) Text("Android reports low memory", Modifier.padding(12.dp),
            color = MaterialTheme.colorScheme.error)
        if (expanded) FlowRow(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            maxItemsInEachRow = 2
        ) {
            VitalReading("App PSS", "${sample.appMiB} MiB")
            VitalReading("Available RAM", "${sample.availableMiB} MiB")
            VitalReading("Battery", sample.battery?.let { "$it%" } ?: "—")
            VitalReading("Battery temp", sample.temperature?.let { "$it °C" } ?: "—")
            VitalReading("Thermal status", sample.status)
        }
    }
}

@Composable
private fun VitalReading(label: String, value: String) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(label) }
            append("  $value")
        },
        style = MaterialTheme.typography.bodySmall
    )
}
