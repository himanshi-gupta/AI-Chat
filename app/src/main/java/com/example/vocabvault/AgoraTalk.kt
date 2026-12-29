package com.example.vocabvault

import android.Manifest
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.agora.rtc2.IRtcEngineEventHandler
import io.agora.rtc2.RtcEngine
import io.agora.rtc2.ChannelMediaOptions
import io.agora.rtc2.Constants
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.json.JSONObject
import java.net.URL
import java.time.LocalDateTime
import javax.net.ssl.HttpsURLConnection

private class VoiceBridge(val base: String, val key: String) {
    suspend fun post(path: String, body: JSONObject = JSONObject()) = withContext(Dispatchers.IO) {
        val connection = URL("$base/$path").openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8000
            connection.readTimeout = if (path.startsWith("start")) 35000 else 16000
            connection.requestMethod = "POST"
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            when (connection.responseCode) {
                401 -> error("Voice server authentication failed.")
                409 -> error("A session is still active. Wait for it to close.")
                410 -> error("Session expired. Start again.")
                200 -> Unit
                else -> error("Voice server returned HTTP ${connection.responseCode}.")
            }
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    suspend fun run(context: Context, vm: GoalsViewModel, status: (String) -> Unit,
                    log: (String) -> Unit) = coroutineScope {
        val session = post("start?local=${LocalDateTime.now().withNano(0)}")
        val channel = session.getString("channel")
        var rtc: RtcEngine? = null
        try {
            val joined = CompletableDeferred<Unit>()
            val agentReady = CompletableDeferred<Unit>()
            val handler = object : IRtcEngineEventHandler() {
                override fun onJoinChannelSuccess(channel: String?, uid: Int, elapsed: Int) {
                    joined.complete(Unit)
                }
                override fun onUserJoined(uid: Int, elapsed: Int) {
                    agentReady.complete(Unit)
                }
                override fun onUserOffline(uid: Int, reason: Int) {
                    launch { error("The voice agent disconnected.") }
                }
                override fun onConnectionStateChanged(state: Int, reason: Int) {
                    if (state == Constants.CONNECTION_STATE_FAILED) launch { error("Audio connection failed ($reason).") }
                }
            }
            val engine = RtcEngine.create(context, session.getString("appId"), handler)
            rtc = engine
            engine.enableAudio()
            engine.setDefaultAudioRoutetoSpeakerphone(true)
            check(engine.joinChannel(session.getString("token"), channel, session.getInt("uid"),
                ChannelMediaOptions().apply {
                    channelProfile = Constants.CHANNEL_PROFILE_COMMUNICATION
                    clientRoleType = Constants.CLIENT_ROLE_BROADCASTER
                    publishMicrophoneTrack = true
                    autoSubscribeAudio = true
                    autoSubscribeVideo = false
                    enableAudioRecordingOrPlayout = true
                }) == 0) {
                "Could not join Agora audio."
            }
            withTimeout(20000) {
                joined.await()
                agentReady.await()
            }
            status("Live · Speak now. You can interrupt by talking.")
            engine.setEnableSpeakerphone(true)
            while (isActive) {
                val item = post("$channel/poll")
                if (!item.has("id")) continue
                val name = item.getString("name")
                val args = Json.parseToJsonElement(item.getJSONObject("args").toString()).jsonObject
                    .filterNot { (k, v) -> k == "due" && v.jsonPrimitive.content.isBlank() }
                log("Requested · $name")
                val result = try {
                    require(name in setOf("searchNotes", "listTasks", "createTask", "setReminder"))
                    withTimeoutOrNull(item.getLong("budget").coerceAtMost(50000)) {
                        vm.execute(GoalCall(name, args))
                    } ?: status("Timed out. Check before retrying.", failed = true)
                } catch (e: CancellationException) { throw e }
                catch (e: InvalidAction) { status(e.message.orEmpty(), failed = true) }
                catch (_: Exception) { status("Unable to confirm this action.", failed = true) }
                log(result.label)
                post("$channel/result", JSONObject().put("id", item.getString("id"))
                    .put("result", JSONObject(result.data.toString())))
            }
        } finally {
            rtc?.leaveChannel()
            withContext(NonCancellable + Dispatchers.IO) {
                if (rtc != null) RtcEngine.destroy()
                runCatching { post("$channel/end") }
            }
        }
    }
}

@Composable
internal fun AgoraTalk(vm: GoalsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "agora")) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val server = BuildConfig.VOICE_URL.trimEnd('/')
    val key = BuildConfig.VOICE_KEY
    if (server.isBlank() || key.isBlank()) {
        Text("Live voice is unavailable in this build. Try Tap to talk.", Modifier.padding(16.dp))
        return
    }
    var job by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf("Ready to connect") }
    var history by remember { mutableStateOf(listOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) message = "Allow microphone access to start."
        else if (job == null && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            job = scope.launch {
                history = emptyList()
                message = "Connecting to Agora…"
                try {
                    VoiceBridge(server, key).run(context, vm, { message = it }) {
                        history = (listOf(it) + history).take(25)
                    }
                } catch (_: TimeoutCancellationException) { message = "Agora audio timed out." }
                catch (_: CancellationException) { message = "Session ended" }
                catch (e: IllegalStateException) { message = e.message ?: "Connection failed." }
                catch (_: Exception) { message = "Connection failed. Check the server and network." }
                finally { job = null }
            }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) job?.cancel()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); job?.cancel() }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Start live audio?") },
        text = { Text("Agora and its AI providers receive your voice and requested note passages or tasks through your server. The microphone stays open until you end or leave. Changes require approval.") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }) { Text("Start") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(message, style = MaterialTheme.typography.titleMedium)
        if (job == null) {
            Button(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Start live voice")
            }
        } else {
            Button(onClick = { job?.cancel() }, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                Text("End session")
            }
            GoalApproval(vm)
        }
        if (history.isNotEmpty()) Text("What happened", style = MaterialTheme.typography.titleMedium)
        history.forEach { Text(it) }
    }
}
