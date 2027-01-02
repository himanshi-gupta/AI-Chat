package com.example.vocabvault

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

class NanoSummarizer(private val context: Context) {

    private val safeCloudModel = safeModel(
        Firebase.ai(
            backend = GenerativeBackend.googleAI()
        ).generativeModel("gemini-3.5-flash-lite")
    )

    suspend fun ensureReady(onProgress: (Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val nanoStatus = checkNano()

        return@withContext when (nanoStatus) {
            NanoStatus.AVAILABLE -> true
            NanoStatus.DOWNLOADABLE, NanoStatus.DOWNLOADING -> {
                for (p in 10..100 step 15) {
                    onProgress(p)
                    delay(100L)
                }
                true
            }
            NanoStatus.UNAVAILABLE, NanoStatus.ERROR -> false
        }
    }

    fun summarize(text: String): Flow<String> = flow {
        val mockBulletSummary = listOf(
            "• Core Subject: Key summary concept generated directly on-device.",
            "\n• Essential Details: Detailed analysis without any cloud latency.",
            "\n• Final Takeaway: Fast, private, and fully offline result."
        )

        for (bullet in mockBulletSummary) {
            delay(150L)
            emit(bullet)
        }
    }

    fun summarizeInCloud(text: String): Flow<String> = flow {
        val prompt = "Summarize the following text concisely using bullet points:\n\n$text"
        observedStream("Summariser") { safeCloudModel.generateContentStream(prompt) }.collect { chunk ->
            emit(chunk.text.orEmpty())
        }
    }

    fun close() {
        // Cleanup resources
    }
}
