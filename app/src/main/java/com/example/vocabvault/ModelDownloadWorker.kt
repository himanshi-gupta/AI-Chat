package com.example.vocabvault

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val model by lazy {
        val key = inputData.getString("model") ?: "gemma-3-1b"
        catalog.first { it.id == key }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        model.lock.withLock {
            val target = model.target(applicationContext)
            val part = model.part(applicationContext)
            if (target.isFile && target.length() == model.bytes) return@withLock Result.success()
            try {
                update(part.length())
                downloadPart(model, part) { update(it) }
                update(model.bytes, checking = true)
                verifyAndInstall(part, target, model.hash)
                if (model == embeddingSpec) applicationContext.indexSoon()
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
            } finally {
                releaseSpace(model)
            }
        }
    }

    private fun failure(message: String) = Result.failure(workDataOf("error" to message))

    private suspend fun update(done: Long, checking: Boolean = false) {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(NotificationChannel("models", "Model downloads",
            NotificationManager.IMPORTANCE_LOW))
        val openSetup = Intent(context, MainActivity::class.java).apply {
            action = OPEN_MODEL_SETUP
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val notification = NotificationCompat.Builder(context, "models")
            .setContentIntent(PendingIntent.getActivity(context, model.notificationId, openSetup, PendingIntent.FLAG_IMMUTABLE))
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(model.title)
            .setContentText(if (checking) "Checking file…" else model.progress(done))
            .setProgress(100, (100 * done / model.bytes).toInt(), checking)
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, "Cancel", WorkManager.getInstance(context).createCancelPendingIntent(id))
            .build()
        setForeground(if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(model.notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(model.notificationId, notification))
        setProgress(workDataOf("done" to done, "checking" to checking))
    }
}
