package com.example.vocabvault

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private class Microphone(private val context: Context) {
    private var active: SpeechRecognizer? = null
    var listening by mutableStateOf(false)
        private set

    fun cancel() {
        val previous = active
        active = null
        listening = false
        previous?.cancel()
        previous?.destroy()
    }

    fun listen(onText: (String) -> Unit, onFailure: (String) -> Unit) {
        cancel()
        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            active = recognizer
            listening = true
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    if (active !== recognizer) return
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    cancel()
                    if (text.isBlank()) onFailure("No speech detected. Try again.") else onText(text)
                }
                override fun onError(error: Int) {
                    if (active !== recognizer) return
                    cancel()
                    onFailure(when (error) {
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Speech recognition needs a connection. Check your network."
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            "I didn't catch that. Tap to try again."
                        else -> "Speech recognition unavailable ($error). Check your phone’s speech settings."
                    })
                }
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
        } catch (_: RuntimeException) {
            cancel()
            onFailure("Could not start the microphone. Check your speech settings.")
        }
    }
}

@Composable
internal fun TalkScreen() {
    var live by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🎙️ Talk", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                FilterChip(!live, { live = false }, { Text("Tap to talk") })
                FilterChip(live, { live = true }, { Text("Live · Agora") })
            }
        }
        if (live) AgoraTalk() else NativeTalk()
    }
}

@Composable
private fun NativeTalk(vm: GoalsViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val prefs = remember { context.getSharedPreferences("talk", Context.MODE_PRIVATE) }
    val mic = remember(context) { Microphone(context) }
    val state by vm.state.collectAsState()
    var consent by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var speaker by remember { mutableStateOf<TextToSpeech?>(null) }
    var ready by remember { mutableStateOf(false) }
    var playReply by remember { mutableStateOf(false) }

    fun stop() {
        playReply = false
        mic.cancel()
        speaker?.stop()
        if (vm.state.value.voice && vm.state.value.running) vm.stop()
    }

    DisposableEffect(lifecycle, vm) {
        val engine = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (!ready) error = "Voice playback unavailable. You can still read replies."
        }
        speaker = engine
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) stop()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            stop()
            engine.shutdown()
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) error = "Allow microphone access in app settings to speak."
        else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && !vm.state.value.running) {
            mic.listen({ text ->
                playReply = true
                vm.start(text, voice = true)
            }, { error = it })
        }
    }
    val reply = state.talkReply()
    fun speak(text: String) {
        if (speaker?.speak(formatGoalSummary(text).text, TextToSpeech.QUEUE_FLUSH, null, "reply") != TextToSpeech.SUCCESS)
            error = "Could not play this reply."
    }
    LaunchedEffect(reply, ready, state.running) {
        if (ready && playReply && reply != null && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            playReply = false
            speak(reply)
        }
    }

    if (consent) AlertDialog(
        onDismissRequest = { consent = false },
        title = { Text("Before you speak") },
        text = { Text("Your Android speech service may send audio online. Gemini receives your transcript, saved preferences and relevant notes or tasks. Your speech engine may process replies online and read them aloud. Changes need your approval.") },
        confirmButton = {
            TextButton(onClick = {
                consent = false
                prefs.edit().putBoolean("accepted", true).apply()
                permission.launch(Manifest.permission.RECORD_AUDIO)
            }) { Text("Continue") }
        },
        dismissButton = { TextButton(onClick = { consent = false }) { Text("Cancel") } }
    )

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                if (mic.listening || state.running) stop()
                else {
                    speaker?.stop()
                    error = null
                    if (prefs.getBoolean("accepted", false)) permission.launch(Manifest.permission.RECORD_AUDIO)
                    else consent = true
                }
            }, enabled = !state.running || state.voice, modifier = Modifier.fillMaxWidth()) {
                Text(when {
                    mic.listening -> "Listening… Tap to cancel"
                    state.running && !state.voice -> "Goals is busy"
                    state.running -> "Stop request"
                    else -> "Tap to talk"
                })
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.voice && !mic.listening) {
                TalkCard("You said", state.goal)
                GoalApproval(vm)
                reply?.let {
                    TalkCard("Reply", formatGoalSummary(it).text)
                    AnswerFeedbackButtons("Talk", state.goal + it)
                    if (ready) Row {
                        TextButton(onClick = { speak(it) }) { Text("Replay") }
                        TextButton(onClick = { speaker?.stop() }) { Text("Stop speaking") }
                    }
                }
                if (state.lines.isNotEmpty()) TalkCard("What happened",
                    state.lines.joinToString("\n") { "• " + it.label })
                if (state.changes.isNotEmpty()) TalkCard("Changes", state.changes.joinToString("\n"))
            } else if (!mic.listening) Text("Try “What tasks are still open?” or “Remind me tomorrow at 10 AM to pay the bill.”")
        }
    }
}

@Composable
private fun TalkCard(title: String, body: String) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(body)
        }
    }
}

// On rejection, report the app's recorded outcomes even if the model claims success.
internal fun GoalState.talkReply(): String? {
    if (!voice || running) return null
    val declined = lines.filter { it.failed && it.label.startsWith("Declined · ") }
    if (declined.isEmpty()) return summary
    return (changes + declined.map { it.label }).joinToString(". ")
}
