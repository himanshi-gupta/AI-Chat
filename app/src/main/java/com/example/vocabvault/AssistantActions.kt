package com.example.vocabvault

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.room.*
import androidx.work.*
import java.time.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "assistant_tasks", indices = [Index(value = ["title"], unique = true)])
data class AssistantTask(
    @ColumnInfo(collate = ColumnInfo.NOCASE) val title: String,
    val due: String?,
    val done: Boolean = false,
    @PrimaryKey(autoGenerate = true) val id: Long = 0
)

@Dao
interface AssistantTaskDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(task: AssistantTask): Long
    @Query("SELECT * FROM assistant_tasks ORDER BY done, due IS NULL, due, id DESC")
    fun all(): Flow<List<AssistantTask>>
    @Query("UPDATE assistant_tasks SET done = :done WHERE id = :id")
    suspend fun mark(id: Long, done: Boolean)
}

internal fun reminderKey(message: String, at: LocalDateTime): String =
    "assistant-" + UUID.nameUUIDFromBytes("$at|${message.trim().lowercase()}".toByteArray())

internal fun Context.scheduleAssistantReminder(message: String, at: LocalDateTime): String {
    if (!notificationsReady()) return "Notifications are off. Reminder not scheduled."
    val wait = Duration.between(Instant.now(), at.atZone(ZoneId.systemDefault()).toInstant())
    if (wait.isNegative || wait.isZero) return "Time has passed. Reminder not scheduled."
    val request = OneTimeWorkRequestBuilder<AssistantReminderWorker>()
        .setInputData(workDataOf("message" to message))
        .setInitialDelay(wait.toMillis(), TimeUnit.MILLISECONDS).build()
    val manager = WorkManager.getInstance(this)
    val key = reminderKey(message, at)
    manager.enqueueUniqueWork(key, ExistingWorkPolicy.KEEP, request).result.get()
    val active = manager.getWorkInfosForUniqueWork(key).get().filterNot { it.state.isFinished }
    return when {
        active.any { it.id == request.id } -> "Reminder scheduled for $at"
        active.isNotEmpty() -> "Reminder already scheduled for $at"
        else -> "Could not confirm reminder status."
    }
}

class AssistantReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val message = inputData.getString("message") ?: return Result.failure()
        if (!applicationContext.notificationsReady()) return Result.failure()
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Yaad reminder").setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).build()
        applicationContext.getSystemService(NotificationManager::class.java)?.notify(id.toString(), 2, notification)
        return Result.success()
    }
}
