package com.example.vocabvault

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.routingStore by preferencesDataStore("routing")
private val policyKey = stringPreferencesKey("cloud")

private fun Context.conditions(ready: Boolean, policy: CloudPolicy): Conditions {
    val cm = getSystemService(ConnectivityManager::class.java)
    val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
    val power = getSystemService(PowerManager::class.java)
    return Conditions(ready, caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true, cm?.isActiveNetworkMetered != false,
        power?.isPowerSaveMode == true, if (Build.VERSION.SDK_INT >= 29) power?.currentThermalStatus ?: 0 else 0, policy)
}

internal data class HybridReply(val source: String = "", val text: String = "", val problem: String? = null,
    val running: Boolean = false)

internal class HybridController(private val app: Context, private val scope: CoroutineScope,
                                private val chat: LocalLlm) {
    val policy = app.routingStore.data.map { prefs ->
        CloudPolicy.entries.find { it.name == prefs[policyKey] } ?: CloudPolicy.WIFI_ONLY
    }.catch { emit(CloudPolicy.NEVER) }.stateIn(scope, SharingStarted.Eagerly, null)
    val reply = MutableStateFlow(HybridReply())
    val log = MutableStateFlow<List<Decision>>(emptyList())
    val preparing = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    private val lock = Mutex()
    private var engine: DeviceEngine? = null
    private var file: File? = null
    private var job: Job? = null
    private val cloud = CloudEngine("Hybrid")
    val busy get() = reply.value.running || lock.isLocked

    fun setPolicy(value: CloudPolicy) {
        scope.launch {
            try {
                app.routingStore.edit { it[policyKey] = value.name }
                message.value = null
            } catch (_: java.io.IOException) { message.value = "Could not save the cloud setting." }
        }
    }

    private suspend fun load(target: File): DeviceEngine {
        if (file == target) engine?.let { return it }
        release()
        val next = DeviceEngine(app, target)
        try {
            withContext(Dispatchers.IO) { next.prepare() }
            file = target
            engine = next
            return next
        } finally {
            if (engine !== next) withContext(NonCancellable) { next.close() }
        }
    }

    private suspend fun release() {
        val current = engine
        engine = null
        file = null
        current?.close()
    }

    suspend fun foreground(target: File?, borrowed: Boolean) {
        try {
            if (target != null && !borrowed) {
                preparing.value = true
                try {
                    lock.withLock { load(target) }
                    message.value = null
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { message.value = "Local model failed to load. Send to retry." }
                catch (_: OutOfMemoryError) { message.value = "Low memory. Try a smaller model." }
                finally { preparing.value = false }
            }
            awaitCancellation()
        } finally {
            stop()
            withContext(NonCancellable) { lock.withLock { release() } }
        }
    }

    fun stop() { job?.cancel() }

    fun send(req: AiRequest, target: File?, borrowed: Boolean) {
        if (busy || policy.value == null) return
        reply.value = HybridReply(running = true)
        job = scope.launch {
            try {
                lock.withLock {
                    val rules = RoutingRules()
                    answer(req, { app.conditions(target?.isFile == true, policy.value ?: CloudPolicy.NEVER) },
                        rules, generate = { where ->
                            when (where) {
                                Where.CLOUD -> cloud.generate(req.prompt)
                                Where.DEVICE -> if (borrowed) chat.harnessStream(req.prompt, isolated = true)
                                    else flow { emitAll(load(requireNotNull(target)).generate(req.prompt)) }
                            }
                        }, clock = SystemClock::elapsedRealtime, log = { d ->
                            log.update { (listOf(d) + it).take(50) }
                        }).flowOn(Dispatchers.Default).collect { event ->
                        reply.update { old -> when (event) {
                            is RouteEvent.Source -> old.copy(source = event.label)
                            is RouteEvent.Piece -> old.copy(text = old.text + event.text)
                            RouteEvent.Reset -> HybridReply(running = true)
                            is RouteEvent.Blocked -> old.copy(problem = event.reason)
                        } }
                    }
                }
            } catch (e: CancellationException) {
                reply.value = HybridReply(problem = "Stopped")
                throw e
            } finally { reply.update { it.copy(running = false) } }
        }
    }
}
