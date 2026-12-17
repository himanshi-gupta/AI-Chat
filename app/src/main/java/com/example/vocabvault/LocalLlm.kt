package com.example.vocabvault

import android.content.Context
import android.os.SystemClock.elapsedRealtime
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class ReplyStats(
    val firstTokenMs: Long,
    val decodedTokens: Int?,
    val tokensPerSecond: Double?
)

@OptIn(ExperimentalApi::class)
class LocalLlm(private val context: Context) {
    private val lock = Mutex()
    private var engine: Engine? = null
    private var chat: Conversation? = null
    var backend = ""
        private set

    suspend fun load(modelFile: File): Long = withContext(Dispatchers.IO) {
        lock.withLock {
            val start = elapsedRealtime()
            require(modelFile.isFile && modelFile.length() > 0) { "Missing or empty model file" }
            ExperimentalFlags.enableBenchmark = true
            for ((name, device) in listOf("GPU" to Backend.GPU(), "CPU" to Backend.CPU())) {
                val candidate = Engine(EngineConfig(
                    modelPath = modelFile.path,
                    backend = device,
                    cacheDir = context.cacheDir.path
                ))
                try {
                    candidate.initialize()
                    chat = createChat(candidate)
                    engine = candidate
                    backend = name
                    break
                } catch (e: Exception) {
                    runCatching { candidate.close() }
                    if (name == "CPU") throw e
                }
            }
            elapsedRealtime() - start
        }
    }

    private fun createChat(engine: Engine) = engine.createConversation(
        ConversationConfig(systemInstruction = Contents.of("Answer clearly in at most five sentences."))
    )

    suspend fun sendMeasured(text: String, onPiece: (String) -> Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            val session = chat ?: createChat(checkNotNull(engine)).also { chat = it }
            val start = elapsedRealtime()
            var first: Long? = null
            try {
                session.sendMessageAsync(text).collect { message ->
                    val piece = message.toString()
                    if (piece.isNotEmpty()) {
                        if (first == null) first = elapsedRealtime()
                        onPiece(piece)
                    }
                }
            } finally {
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) session.cancelProcess()
            }
            val firstTime = checkNotNull(first) { "Empty reply. Try starting a new chat." }
            // Keep user-visible latency separate from the runtime's decode throughput.
            val benchmark = try {
                session.getBenchmarkInfo()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("LocalLlm", "Benchmark unavailable", e)
                null
            }
            val tokens = benchmark?.lastDecodeTokenCount?.takeIf { it > 0 }
            ReplyStats(
                firstTokenMs = firstTime - start,
                decodedTokens = tokens,
                tokensPerSecond = benchmark?.lastDecodeTokensPerSecond?.takeIf {
                    tokens != null && it.isFinite() && it > 0
                }
            )
        }
    }

    suspend fun reset() = withContext(Dispatchers.IO) {
        lock.withLock {
            chat?.close()
            chat = null
        }
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                chat?.close()
            } finally {
                engine?.close()
            }
        }
    }
}
