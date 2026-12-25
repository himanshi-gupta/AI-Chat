package com.example.vocabvault

import android.content.Context
import java.io.File
import kotlinx.coroutines.sync.Mutex

internal data class ModelSpec(
    val id: String, val title: String, val bytes: Long, val notificationId: Int,
    val hash: String, val url: String
) {
    // Keep the original work name and filename for existing Gemma downloads.
    val workName = if (id == "gemma-3-1b") "model-download" else "model-download-$id"
    val filename = "$id-${hash.take(12)}.litertlm"
    val lock = Mutex()
    fun target(context: Context) = File(context.noBackupFilesDir, filename)
    fun part(context: Context) = File(context.noBackupFilesDir, "$filename.part")
    fun progress(done: Long) = "${done / 1_000_000} of ${bytes / 1_000_000} MB"
}

internal const val EMBEDDING_FILE = "embeddinggemma-2-text-270m.litertlm"
internal val embeddingSpec = ModelSpec("embeddinggemma-2-text-270m", "EmbeddingGemma 2 · Meaning Lab", 164626432, 1205,
    "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb",
    "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/9be6e8b90982095dc05c2bd162e4b954ee4dbac7/$EMBEDDING_FILE")

internal val catalog = listOf(
    embeddingSpec,
    ModelSpec("gemma-3-1b", "Gemma 3 1B", 584_417_280, 1201,
        "1325ae366d31950f137c9c357b9fa89448b176d76998180c08ceaca78bba98be",
        "https://huggingface.co/On-device/Gemma3-1B-IT-litert-lm/resolve/a80fead6e2330d45cc5fc2873780e424bd91579f/gemma3-1b-it-int4.litertlm"),
    ModelSpec("smollm2-135m", "SmolLM2 135M", 142_819_328, 1202,
        "ccdc5c85735743f081b7d44ca309cab569f76c0f2f0e8e163449a63721969c37",
        "https://huggingface.co/litert-community/SmolLM2-135M-Instruct/resolve/f7e76881373410af03873a1d92e939495ba98f7b/SmolLM2_135M_Instruct.litertlm"),
    ModelSpec("qwen3-06b", "Qwen3 0.6B", 343_490_560, 1203,
        "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0",
        "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/8d42ab5f1db14cad987fac57aeb17d070f9e180d/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm"),
    ModelSpec("smollm2-360m", "SmolLM2 360M", 373_719_040, 1204,
        "8e2834da211b439751af968ed650febdde5a8cb8d88bc6c1a3059f049caa5c2e",
        "https://huggingface.co/litert-community/SmolLM2-360M-Instruct/resolve/327625a06971d1333da38549f7680e30ced80a6e/SmolLM2_360M_instruct.litertlm")
)

internal fun File.modelTitle() = catalog.find { it.filename == name }?.title
    ?: if (name == "gemma.litertlm") "Gemma 3 1B · manual" else nameWithoutExtension

internal fun Context.manualModels() = getExternalFilesDir(null)?.listFiles().orEmpty()
    .filter { it.isFile && !it.name.startsWith("embeddinggemma", true) && it.extension.equals("litertlm", true) && it.length() > 0 }
    .sortedBy { it.name != "gemma.litertlm" }
