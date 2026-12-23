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
import com.google.ai.edge.litertlm.SamplerConfig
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
class LocalLlm(private val context: Context, private val benchmarkMode: Boolean = false) {
    private val lock = Mutex()
    private var engine: Engine? = null
    private var chat: Conversation? = null
    var backend = ""
        private set

    internal suspend fun load(modelFile: File, mode: BenchBackend = BenchBackend.AUTO): Long = withContext(Dispatchers.IO) {
        lock.withLock {
            val start = elapsedRealtime()
            require(modelFile.isFile && modelFile.length() > 0) { "Missing or empty model file" }
            ExperimentalFlags.enableBenchmark = true
            for (name in mode.attempts) {
                val device = if (name == "GPU") Backend.GPU() else Backend.CPU()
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
                    if (name == mode.attempts.last()) throw e
                }
            }
            elapsedRealtime() - start
        }
    }

    private fun createChat(engine: Engine) = engine.createConversation(
        if (benchmarkMode) ConversationConfig(
            systemInstruction = Contents.of("Answer briefly and exactly as asked."),
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.1)
        ) else ConversationConfig(systemInstruction = Contents.of("Answer clearly in at most five sentences."))
    )

    // Emit directly so the harness timestamps each piece before any benchmark bookkeeping.
    internal fun harnessStream(prompt: String, isolated: Boolean = false) = kotlinx.coroutines.flow.flow {
        lock.withLock {
            if (!isolated) {
                chat?.close()
                chat = null
            }
            val session = checkNotNull(engine).createConversation(ConversationConfig(
                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.1)
            ))
            if (!isolated) chat = session
            try {
                session.sendMessageAsync(prompt, maxOutputToken = REPLY_LIMIT).collect { emit(it.toString()) }
            } finally {
                try {
                    if (!kotlinx.coroutines.currentCoroutineContext().isActive) session.cancelProcess()
                } finally {
                    if (isolated) session.close()
                }
            }
        }
    }

    suspend fun sendMeasured(text: String, limit: Int? = null, onPiece: (String) -> Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            val session = chat ?: createChat(checkNotNull(engine)).also { chat = it }
            val start = elapsedRealtime()
            var first: Long? = null
            try {
                session.sendMessageAsync(text, maxOutputToken = limit).collect { message ->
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
                chat = null
                val active = engine
                engine = null
                active?.close()
            }
        }
    }
}
