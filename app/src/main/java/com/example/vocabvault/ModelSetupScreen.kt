package com.example.vocabvault

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.*
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*

internal data class DownloadRow(
    val model: ModelSpec,
    val file: File,
    val status: String,
    val done: Long,
    val ready: Boolean = false,
    val active: Boolean = false,
    val checking: Boolean = false,
    val failed: Boolean = false
)

internal data class LibraryState(
    val rows: List<DownloadRow> = emptyList(),
    val manual: List<File> = emptyList(),
    val free: Long = 0
) {
    val installed = rows.filter { it.ready && it.model != embeddingSpec }.map { it.file } + manual
}

class ModelSetupViewModel(private val app: Application) : AndroidViewModel(app) {
    private val work = WorkManager.getInstance(app)
    private val prefs = app.getSharedPreferences("setup", 0)
    internal val wifi = MutableStateFlow(prefs.getBoolean("wifi", true))
    private val refresh = MutableStateFlow(0)
    private val jobs = catalog.map { work.getWorkInfosForUniqueWorkFlow(it.workName) }
    internal val state = combine(combine(jobs) { it.toList() }, wifi, refresh) { lists, unmetered, _ ->
        val rows = catalog.mapIndexed { index, model ->
            val infos = lists[index]
            val info = infos.firstOrNull { !it.state.isFinished } ?: infos.firstOrNull()
            val target = model.target(app)
            val done = model.part(app).length()
            val row = DownloadRow(model, target, "Not downloaded", done)
            when {
                target.isFile && target.length() == model.bytes ->
                    row.copy(status = "Installed · Verified", ready = true)
                info?.state == WorkInfo.State.RUNNING -> {
                    val checking = info.progress.getBoolean("checking", false)
                    row.copy(status = if (checking) "Verifying…" else model.progress(done),
                        active = true, checking = checking)
                }
                info != null && !info.state.isFinished -> row.copy(active = true, status = when {
                    info.runAttemptCount > 0 -> "Waiting to retry"
                    unmetered -> "Queued · Needs unmetered internet and storage"
                    else -> "Queued · Needs internet and storage"
                })
                info?.state == WorkInfo.State.FAILED -> row.copy(failed = true,
                    status = info.outputData.getString("error") ?: "Download failed")
                done > 0 -> row.copy(status = "Paused · ${model.progress(done)}")
                else -> row
            }
        }
        LibraryState(rows, app.manualModels(), app.noBackupFilesDir.usableSpace)
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryState())

    fun rescan() { refresh.value++ }

    fun setWifi(value: Boolean) {
        wifi.value = value
        prefs.edit().putBoolean("wifi", value).apply()
        state.value.rows.filter { it.active && !it.checking }.forEach { start(it.model, true) }
    }

    internal fun start(model: ModelSpec, replace: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf("model" to model.id))
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(if (wifi.value) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        work.enqueueUniqueWork(model.workName,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    internal fun pause(model: ModelSpec) { work.cancelUniqueWork(model.workName) }
}

@Composable
fun ModelSetupScreen(onLab: () -> Unit, onChat: () -> Unit, vm: ModelSetupViewModel = viewModel(),
                     chat: LocalLlmViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val wifi by vm.wifi.collectAsState()
    val ui by chat.uiState.collectAsState()
    val bench by chat.bench.collectAsState()
    val harness by chat.harness.collectAsState()
    val busy = harness.progress != null || ui.isStreaming || ui.loadState is ModelLoadState.Loading || bench.progress != null
    val context = LocalContext.current
    var denied by rememberSaveable { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        denied = !it
        catalog.find { model -> model.id == pending }?.let { model -> vm.start(model) }
        pending = null
    }
    LaunchedEffect(vm) { vm.rescan() }
    fun open(file: File) {
        chat.chooseModel(file)
        onChat()
    }
    deleting?.let { file ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text("Delete model file?") },
            text = { Text("${file.name}\n\nFree ${file.length()/1_000_000} MB. Deleting the current model also clears its chat.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    deleting = null
                    chat.deleteModel(file) { message ->
                        error = message
                        vm.rescan()
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } })
    }
    Column {
        Surface(Modifier.fillMaxWidth(), tonalElevation = 2.dp) {
            Row(Modifier.height(44.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("📥 Model Setup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Unmetered networks only", fontWeight = FontWeight.SemiBold)
                    Text(if (wifi) "Usually Wi-Fi" else "Mobile data may be used", style = MaterialTheme.typography.bodySmall)
                }
                Switch(wifi, onCheckedChange = vm::setWifi)
            }
            if (state.rows.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
            else Text("${state.rows.count { it.ready } + state.manual.size} installed  ·  ${state.free / 1_000_000} MB available",
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            if (denied) Text("Notifications are off. Track downloads here.")
            if (busy) Text("Finish the active chat response, model load or benchmark to switch or delete.")
            if (ui.messages.isNotEmpty()) Text("Switching models starts a new chat.", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.rows.forEach { row ->
                val model = row.model
                ModelCard(model.title, model.bytes, row.status, row.failed,
                    if (row.active || row.done > 0) row.done else null, row.checking) {
                    if (!row.active && (row.ready || row.done > 0)) {
                        TextButton(enabled = !busy, onClick = {
                            deleting = if (row.ready) row.file else model.part(context)
                        }) { Text("Delete") }
                    }
                    when {
                        row.ready && model == embeddingSpec -> Button(onClick = onLab) { Text("Meaning Lab") }
                        row.ready -> Button(enabled = !busy, onClick = { open(row.file) }) { Text("Chat") }
                        row.checking -> Unit
                        row.active -> OutlinedButton(onClick = { vm.pause(model) }) { Text("Pause") }
                        else -> Button(enabled = pending == null, onClick = {
                            if (!denied && Build.VERSION.SDK_INT >= 33 &&
                                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                pending = model.id
                                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else vm.start(model)
                        }) { Text(if (row.failed) "Retry" else if (row.done > 0) "Resume" else "Download") }
                    }
                }
            }
            if (state.manual.isNotEmpty()) Text("Manual installs", fontWeight = FontWeight.Bold)
            state.manual.forEach { file ->
                ModelCard(file.modelTitle(), file.length(), "On this device") {
                    TextButton(enabled = !busy, onClick = { deleting = file }) { Text("Delete") }
                    Button(enabled = !busy, onClick = { open(file) }) { Text("Chat") }
                }
            }
            Text("Downloads from Hugging Face are checked with SHA-256 before installation.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ModelCard(title: String, bytes: Long, status: String, failed: Boolean = false,
                      done: Long? = null, checking: Boolean = false, actions: @Composable RowScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text("${bytes / 1_000_000} MB", style = MaterialTheme.typography.labelMedium)
            }
            if (checking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            else if (done != null) LinearProgressIndicator(progress = { (done.toFloat() / bytes).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            if (failed) Text(status, color = MaterialTheme.colorScheme.error)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (failed) "" else status, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                actions()
            }
        }
    }
}
