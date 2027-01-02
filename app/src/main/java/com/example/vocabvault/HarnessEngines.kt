package com.example.vocabvault

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.flow.map
import java.io.File

internal const val REPLY_LIMIT = 512
internal const val CLOUD_MODEL = "gemini-3.5-flash-lite"

internal class DeviceEngine(context: Context, private val file: File) : InferenceEngine {
    private val llm = LocalLlm(context, benchmarkMode = true)
    override val where = Where.DEVICE
    override val name get() = "${file.modelTitle()} · ${llm.backend.ifEmpty { "Device" }}"
    override suspend fun prepare() { llm.load(file) }
    override fun generate(prompt: String) = llm.harnessStream(prompt)
    override suspend fun close() { llm.close() }
}

internal class CloudEngine(private val feature: String = "Harness") : InferenceEngine {
    override val name = "Cloud · $CLOUD_MODEL"
    override val where = Where.CLOUD
    private val model by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = CLOUD_MODEL,
            generationConfig = generationConfig {
                temperature = 0.1f
                topK = 1
                maxOutputTokens = REPLY_LIMIT
            }
        )
    }
    override suspend fun prepare() { model }
    override fun generate(prompt: String) = observedStream(feature) { model.generateContentStream(prompt) }.map { it.text.orEmpty() }
    override suspend fun close() = Unit
}

internal fun Context.inferenceHarness(): InferenceHarness {
    val cm = getSystemService(ConnectivityManager::class.java)
    val power = getSystemService(PowerManager::class.java)
    return InferenceHarness(SystemClock::elapsedRealtime, network = {
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile"
            else -> "Other"
        }
    }, thermal = { if (Build.VERSION.SDK_INT >= 29) power?.currentThermalStatus else null })
}
