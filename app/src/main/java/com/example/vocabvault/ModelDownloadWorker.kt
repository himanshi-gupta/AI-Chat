package com.example.vocabvault

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val DOWNLOAD_WORK = "model-download"
internal fun Context.downloadedModel() = File(noBackupFilesDir, "gemma-3-1b-${MODEL_HASH.take(12)}.litertlm")
internal fun Context.partialModel() = File(noBackupFilesDir, downloadedModel().name + ".part")
internal fun Context.legacyModel() = getExternalFilesDir(null)?.resolve("gemma.litertlm")
internal fun Context.chatModel() = downloadedModel().takeIf { it.isFile } ?: legacyModel() ?: downloadedModel()

// REPLACE can start a new worker while a cancelled network read is still unwinding.
private val transferLock = Mutex()

class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        transferLock.withLock {
            val target = applicationContext.downloadedModel()
            val part = applicationContext.partialModel()
            if (target.isFile) return@withLock Result.success()
            try {
                update(part.length())
                downloadPart(part) { update(it) }
                update(MODEL_BYTES, checking = true)
                verifyAndInstall(part, target, MODEL_HASH)
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (runAttemptCount < 5) Result.retry()
                else failure("Download interrupted. Check your connection and storage.")
            } catch (e: TransferFailure) {
                failure(e.message ?: "Download failed.")
            } catch (e: Exception) {
                failure("Could not run the download. Reopen the app and try again.")
            }
        }
    }

    private fun failure(message: String) = Result.failure(workDataOf("error" to message))

    private suspend fun update(done: Long, checking: Boolean = false) {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(NotificationChannel("models", "Model downloads",
            NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(context, "models")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Gemma 3 1B")
            .setContentText(if (checking) "Checking file…" else downloadLabel(done))
            .setProgress(100, (100 * done / MODEL_BYTES).toInt(), checking)
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, "Cancel", WorkManager.getInstance(context).createCancelPendingIntent(id))
            .build()
        setForeground(if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(1201, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(1201, notification))
        setProgress(workDataOf("done" to done, "checking" to checking))
    }
}

internal fun downloadLabel(done: Long) = "${done / 1_000_000} of ${MODEL_BYTES / 1_000_000} MB"
