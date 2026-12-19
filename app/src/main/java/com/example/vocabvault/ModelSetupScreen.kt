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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*

internal data class SetupState(
    val status: String = "Looking for model…",
    val ready: Boolean = false,
    val active: Boolean = false,
    val checking: Boolean = false,
    val done: Long = 0,
    val failed: Boolean = false,
    val legacy: Boolean = false,
    val scanned: Boolean = false
)

class ModelSetupViewModel(app: Application) : AndroidViewModel(app) {
    private val work = WorkManager.getInstance(app)
    private val prefs = app.getSharedPreferences("setup", 0)
    internal val wifi = MutableStateFlow(prefs.getBoolean("wifi", true))
    private val refresh = MutableStateFlow(0)
    internal val state = combine(work.getWorkInfosForUniqueWorkFlow(DOWNLOAD_WORK), wifi, refresh) {
            infos, unmetered, _ ->
        val info = infos.firstOrNull { !it.state.isFinished } ?: infos.firstOrNull()
        val done = app.partialModel().length()
        val legacy = app.legacyModel()?.isFile == true
        val base = SetupState(if (legacy) "Manual model available" else "Not downloaded", legacy = legacy, scanned = true, done = done)
        when {
            app.downloadedModel().isFile -> base.copy(status = "Ready · SHA-256 verified", ready = true)
            info?.state == WorkInfo.State.RUNNING -> {
                val checking = info.progress.getBoolean("checking", false)
                val bytes = info.progress.getLong("done", done)
                base.copy(status = if (checking) "Checking file…" else downloadLabel(bytes),
                    active = true, checking = checking, done = bytes)
            }
            info != null && !info.state.isFinished -> base.copy(active = true,
                status = when {
                    info.runAttemptCount > 0 -> "Interrupted · waiting to retry"
                    unmetered -> "Waiting for unmetered Wi-Fi, storage or Android scheduling"
                    else -> "Waiting for network, storage or Android scheduling"
                })
            info?.state == WorkInfo.State.FAILED -> base.copy(failed = true,
                status = info.outputData.getString("error") ?: "Download failed")
            done > 0 -> base.copy(status = "Paused · ${downloadLabel(done)} saved")
            else -> base
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SetupState())

    fun rescan() { refresh.value++ }

    fun setWifi(value: Boolean) {
        wifi.value = value
        prefs.edit().putBoolean("wifi", value).apply()
        if (state.value.active) start(true)
    }

    fun start(replace: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(if (wifi.value) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        work.enqueueUniqueWork(DOWNLOAD_WORK,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    fun cancel() { work.cancelUniqueWork(DOWNLOAD_WORK) }
}

@Composable
fun ModelSetupScreen(onChat: () -> Unit, vm: ModelSetupViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val wifi by vm.wifi.collectAsState()
    val context = LocalContext.current
    val links = LocalUriHandler.current
    var denied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        denied = !it
        vm.start()
    }
    LaunchedEffect(vm) { vm.rescan() }
    Column {
        Surface(Modifier.fillMaxWidth(), tonalElevation = 2.dp) {
            Row(Modifier.height(44.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("📥 Model Setup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Gemma 3 1B · INT4", style = MaterialTheme.typography.headlineSmall)
            Text("584 MB · Stored privately on this phone for offline chat.")
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(state.status, fontWeight = FontWeight.Bold,
                        color = if (state.failed) MaterialTheme.colorScheme.error else LocalContentColor.current)
                    if (state.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (!state.ready && (state.active || state.done > 0)) {
                        LinearProgressIndicator(progress = { (state.done.toFloat() / MODEL_BYTES).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth())
                    }
                    if (state.ready) {
                        Button(onClick = onChat, modifier = Modifier.fillMaxWidth()) { Text("Start chatting") }
                    } else if (state.scanned) {
                        if (state.legacy && !state.active) {
                            Text("You already have a manually installed model. Downloading adds a separate verified copy.")
                            OutlinedButton(onClick = onChat) { Text("Use existing model") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Wi-Fi only (unmetered)", Modifier.weight(1f))
                            Switch(wifi, onCheckedChange = vm::setWifi, enabled = !state.checking)
                        }
                        if (!wifi) Text("Mobile data may be used.")
                        if (state.active) {
                            OutlinedButton(onClick = vm::cancel) { Text("Cancel and keep progress") }
                        } else {
                            Button(onClick = {
                                if (!denied && Build.VERSION.SDK_INT >= 33 &&
                                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else vm.start()
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(when {
                                    state.failed -> "Try again"
                                    state.done > 0 -> "Resume download"
                                    else -> "Download model"
                                })
                            }
                        }
                        if (denied) Text("Notifications are off. You can track progress here.")
                    }
                }
            }
            Text("Source: On-device community mirror on Hugging Face. The app checks the file against the LiteRT Community SHA-256 before installation.",
                style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { links.openUri("https://ai.google.dev/gemma/terms") }) { Text("Gemma terms of use") }
        }
    }
}
