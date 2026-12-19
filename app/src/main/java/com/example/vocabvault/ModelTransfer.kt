package com.example.vocabvault

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.FileOutputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val MODEL_BYTES = 584_417_280L
// Match the LFS digest of litert-community/Gemma3-1B-IT, revision a9bd856.
internal const val MODEL_HASH = "1325ae366d31950f137c9c357b9fa89448b176d76998180c08ceaca78bba98be"
internal const val MODEL_URL = "https://huggingface.co/On-device/Gemma3-1B-IT-litert-lm/resolve/a80fead6e2330d45cc5fc2873780e424bd91579f/gemma3-1b-it-int4.litertlm"

internal class TransferFailure(message: String) : Exception(message)

internal fun resumeOffset(status: Int, range: String?, requested: Long, total: Long): Long {
    if (status == 200) return 0
    if (status == 206 && range == "bytes $requested-${total - 1}/$total") return requested
    if (status in 500..599 || status == 408 || status == 429) throw IOException("Server busy")
    throw TransferFailure("Unexpected download response (HTTP $status).")
}

internal suspend fun downloadPart(part: File, progress: suspend (Long) -> Unit) {
    if (part.length() > MODEL_BYTES && !part.delete()) throw TransferFailure("Cannot reset partial file.")
    val requested = part.length()
    if (requested == MODEL_BYTES) return
    requireSpace(part, requested)
    val connection = URL(MODEL_URL).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (requested > 0) connection.setRequestProperty("Range", "bytes=$requested-")
        val offset = resumeOffset(connection.responseCode, connection.getHeaderField("Content-Range"),
            requested, MODEL_BYTES)
        if (offset != requested) requireSpace(part, offset)
        connection.inputStream.use { input ->
            writeResponse(input, part, offset, MODEL_BYTES, progress)
        }
    } finally {
        connection.disconnect()
    }
}

private fun requireSpace(part: File, offset: Long) {
    val missing = MODEL_BYTES - offset + 100_000_000 - part.parentFile!!.usableSpace
    if (missing > 0) throw TransferFailure("Free another ${missing / 1_000_000 + 1} MB and try again.")
}

internal suspend fun writeResponse(
    input: InputStream, part: File, offset: Long, total: Long, progress: suspend (Long) -> Unit
) {
    var done = offset
    currentCoroutineContext().ensureActive()
    FileOutputStream(part, offset > 0).use { output ->
        val buffer = ByteArray(64 * 1024)
        progress(done)
        var last = done
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            if (done + count > total) throw TransferFailure("Unexpected model size.")
            output.write(buffer, 0, count)
            done += count
            if (done - last >= 4_000_000 || done == total) {
                progress(done)
                last = done
            }
        }
        if (done != total) throw IOException("Incomplete download")
    }
}

internal suspend fun verifyAndInstall(part: File, target: File, expected: String) {
    val digest = MessageDigest.getInstance("SHA-256")
    part.inputStream().use { input ->
        val buffer = ByteArray(1024 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    val hash = digest.digest().joinToString("") { "%02x".format(it) }
    if (hash != expected) {
        part.delete()
        throw TransferFailure("Checksum mismatch. The download was discarded.")
    }
    currentCoroutineContext().ensureActive()
    if (!part.renameTo(target)) throw TransferFailure("Could not install the verified file.")
}
