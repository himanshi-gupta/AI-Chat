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

internal class TransferFailure(message: String) : Exception(message)

internal fun resumeOffset(status: Int, range: String?, requested: Long, total: Long): Long {
    if (status == 200) return 0
    if (status == 206 && range == "bytes $requested-${total - 1}/$total") return requested
    if (status in 500..599 || status == 408 || status == 429) throw IOException("Server busy")
    throw TransferFailure("Unexpected download response (HTTP $status).")
}

internal suspend fun downloadPart(model: ModelSpec, part: File, progress: suspend (Long) -> Unit) {
    if (part.length() > model.bytes && !part.delete()) throw TransferFailure("Cannot reset partial file.")
    val requested = part.length()
    if (requested == model.bytes) return
    requireSpace(model, part, requested)
    val connection = URL(model.url).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (requested > 0) connection.setRequestProperty("Range", "bytes=$requested-")
        val offset = resumeOffset(connection.responseCode, connection.getHeaderField("Content-Range"),
            requested, model.bytes)
        if (offset != requested) requireSpace(model, part, offset)
        connection.inputStream.use { input ->
            writeResponse(input, part, offset, model.bytes, progress)
        }
    } finally {
        connection.disconnect()
    }
}

// Concurrent workers share the same free space on disk.
private val reservations = mutableMapOf<ModelSpec, File>()

internal fun releaseSpace(model: ModelSpec) {
    synchronized(reservations) { reservations.remove(model) }
}

private fun requireSpace(model: ModelSpec, part: File, offset: Long) {
    val reserved = synchronized(reservations) {
        val others = reservations.filterKeys { it != model }.entries.sumOf { (spec, file) ->
            (spec.bytes - file.length()).coerceAtLeast(0)
        }
        reservations[model] = part
        others
    }
    val missing = reserved + model.bytes - offset + 100_000_000 - part.parentFile!!.usableSpace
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
