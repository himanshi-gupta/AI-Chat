package com.example.vocabvault

import android.content.Context
import com.google.ai.edge.litertlm.*
import java.io.File
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun dot(a: FloatArray, b: FloatArray): Float {
    require(a.size == b.size && a.isNotEmpty())
    return a.indices.sumOf { a[it].toDouble() * b[it] }.toFloat()
}

internal fun normalize(a: FloatArray): FloatArray {
    val length = sqrt(dot(a, a))
    require(length.isFinite() && length > 0)
    return FloatArray(a.size) { a[it] / length }
}

internal fun cosine(a: FloatArray, b: FloatArray) = dot(a, b).coerceIn(-1f, 1f)

@OptIn(ExperimentalApi::class)
internal object Embedder {
    private var engine: EmbeddingEngine? = null
    private var source: File? = null

    fun file(context: Context): File? = sequenceOf(embeddingSpec.target(context),
        context.getExternalFilesDir(null)?.let { File(it, EMBEDDING_FILE) })
        .filterNotNull().firstOrNull { it.isFile && it.length() > 0 }

    // Caller holds the model's lock, also used for deletion.
    fun closeLocked() {
        engine?.close()
        engine = null
        source = null
    }

    private suspend fun embed(context: Context, input: String) = withContext(Dispatchers.Default) {
        embeddingSpec.lock.withLock {
            val model = checkNotNull(file(context)) { "Download EmbeddingGemma 2 in Model Setup." }
            if (source != model) closeLocked()
            val ready = engine ?: EmbeddingEngine(EmbeddingEngineConfig(
                modelPath = model.absolutePath, backend = Backend.CPU(), cacheDir = context.cacheDir.absolutePath
            )).also {
                try { it.initialize() } catch (e: Exception) { it.close(); throw e }
                engine = it
                source = model
            }
            normalize(ready.computeEmbedding(listOf(InputData.Text(input))).embedding)
        }
    }

    suspend fun forSimilarity(context: Context, text: String, prefix: Boolean = true) =
        embed(context, if (prefix) "task: sentence similarity | query: ${text.trim()}" else text.trim())

    suspend fun forQuery(context: Context, text: String) =
        embed(context, "task: search result | query: ${text.trim()}")

    suspend fun forDocument(context: Context, title: String, text: String) =
        embed(context, "title: ${title.ifBlank { "none" }} | text: ${text.trim()}")
}
