package com.example.vocabvault

import android.content.Context
import android.os.SystemClock.elapsedRealtime
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class ReplyStats(val firstTokenMs: Long, val tokensPerSecond: Double?)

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
            var decodedChars = 0
            try {
                session.sendMessageAsync(text).collect { message ->
                    val piece = message.toString()
                    if (piece.isNotEmpty()) {
                        if (first == null) first = elapsedRealtime() else decodedChars += piece.length
                        onPiece(piece)
                    }
                }
            } finally {
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) session.cancelProcess()
            }
            val firstTime = checkNotNull(first) { "Empty reply. Try starting a new chat." }
            // Rough English estimate, excluding the wait for the first piece.
            val decodeMs = elapsedRealtime() - firstTime
            val speed = if (decodeMs > 0 && decodedChars > 0) decodedChars * 250.0 / decodeMs else null
            ReplyStats(firstTime - start, speed)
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
