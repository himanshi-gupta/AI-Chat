package com.example.vocabvault

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
internal fun HybridScreen(onSetup: () -> Unit) {
    val vm = viewModel<LocalLlmViewModel>()
    val setup = viewModel<ModelSetupViewModel>()
    val controller = vm.hybrid
    val library by setup.state.collectAsState()
    val selected by vm.selectedModel.collectAsState()
    val chat by vm.uiState.collectAsState()
    val bench by vm.bench.collectAsState()
    val harness by vm.harness.collectAsState()
    val policy by controller.policy.collectAsState()
    val reply by controller.reply.collectAsState()
    val log by controller.log.collectAsState()
    val preparing by controller.preparing.collectAsState()
    val message by controller.message.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val busy = bench.progress != null || harness.progress != null || chat.isStreaming ||
        chat.loadState is ModelLoadState.Loading
    val borrowed = chat.loadState is ModelLoadState.Loaded
    LaunchedEffect(library.installed, chat.loadState) {
        if (library.rows.isNotEmpty()) vm.syncModels(library.installed)
    }
    val target = selected?.takeIf { it in library.installed }
    LaunchedEffect(lifecycle, target, borrowed, busy) {
        if (!busy) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            setup.rescan()
            controller.foreground(target, borrowed)
        }
    }
    var kind by remember { mutableStateOf(Kind.SHORT) }
    var input by remember { mutableStateOf("") }
    var privateText by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    Column {
        Surface(Modifier.fillMaxWidth(), tonalElevation = 2.dp) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("🔀 Hybrid", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = { showLog = !showLog }) { Text(if (showLog) "Back to chat" else "Route log (${log.size})") }
            }
        }
        if (showLog) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("Last 50 decisions in this session · newest first")
                log.forEach { d ->
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    Text("${d.kind.title} · ${d.route} · ${d.ms} ms", fontWeight = FontWeight.Bold)
                    Text("${d.reason} · ${if (d.fallback) "Fallback · " else ""}${d.outcome}")
                }
            }
        } else Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("On-device model", Modifier.weight(0.85f), style = MaterialTheme.typography.titleSmall)
                Box(Modifier.weight(1.15f)) {
                    if (library.installed.isEmpty()) {
                        OutlinedButton(onClick = onSetup, enabled = !reply.running) { Text("Download a model") }
                    } else {
                        InstalledModelPicker(library.installed, target, chat.messages.isNotEmpty(),
                            !busy && !preparing && !reply.running, onSetup, vm::chooseHybridModel, compact = true)
                    }
                }
            }
            Text("Use the cloud", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CloudPolicy.entries.forEach { value ->
                    FilterChip(policy == value, { controller.setPolicy(value) }, { Text(value.title) },
                        enabled = !reply.running && policy != null)
                }
            }
            Text("Tasks", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Kind.entries.forEach { value ->
                    FilterChip(kind == value, { kind = value }, { Text(value.title) }, enabled = !reply.running)
                }
            }
            OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 7,
                enabled = !reply.running, label = { Text(when (kind) {
                    Kind.SHORT -> "Ask a question"
                    Kind.SUMMARY -> "Text to summarise"
                    Kind.JSON -> "Describe fields and paste source text"
                }) })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Keep this private", Modifier.weight(1f))
                Switch(privateText, { privateText = it }, enabled = !reply.running)
            }
            Text(if (privateText || policy == CloudPolicy.NEVER) "This request stays on your phone."
                else "Gemini may receive this request, including on fallback." +
                    if (policy == CloudPolicy.WIFI_ONLY) " Unmetered Wi-Fi only." else " Mobile data allowed.",
                style = MaterialTheme.typography.bodySmall)
            message?.let { Text(it) }
            if (busy) Text("Wait for chat or benchmarking to finish.")
            if (reply.running) OutlinedButton(onClick = controller::stop, modifier = Modifier.fillMaxWidth()) { Text("Stop") }
            else Button(enabled = input.isNotBlank() && !busy && !preparing && policy != null &&
                library.rows.isNotEmpty() && (target != null || library.installed.isEmpty()),
                modifier = Modifier.fillMaxWidth(), onClick = {
                    val prompt = when (kind) {
                        Kind.SHORT -> "Answer briefly. "
                        Kind.SUMMARY -> "Summarise in three bullets. "
                        Kind.JSON -> "Return only valid JSON. "
                    } + input.trim()
                    controller.send(AiRequest(kind, prompt, privateText), target, borrowed)
                }) { Text(if (preparing) "Preparing model…" else "Send") }
            if (reply.source.isNotEmpty()) Surface(shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer) {
                Text(reply.source, Modifier.padding(10.dp), style = MaterialTheme.typography.labelLarge)
            }
            reply.problem?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
                if (target == null) TextButton(onClick = onSetup) { Text("Open Model Setup") }
                else if (it.contains("too long")) Text("Shorten the text and send again.")
            }
            if (reply.text.isNotEmpty()) SelectionContainer { Text(reply.text) }
        }
    }
}
