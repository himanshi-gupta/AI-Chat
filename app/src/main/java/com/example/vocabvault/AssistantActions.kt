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

@Entity(tableName = "scheduled_reminders")
data class ScheduledReminder(@PrimaryKey val workId: String, val message: String, val scheduledAt: Long)

@Dao
interface ReminderDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) fun record(row: ScheduledReminder)
    @Query("SELECT * FROM scheduled_reminders") fun observe(): Flow<List<ScheduledReminder>>
    @Query("DELETE FROM scheduled_reminders WHERE workId IN (:ids)") suspend fun remove(ids: List<String>)
}

internal fun reminderKey(message: String, at: LocalDateTime): String =
    "assistant-" + UUID.nameUUIDFromBytes("$at|${message.trim().lowercase()}".toByteArray())

internal data class ScheduleResult(val message: String, val created: Boolean = false, val failed: Boolean = false)

internal fun Context.scheduleAssistantReminder(message: String, at: LocalDateTime) =
    enqueueAssistantReminder(message, at).message

internal fun Context.enqueueAssistantReminder(message: String, at: LocalDateTime): ScheduleResult {
    if (!notificationsReady()) return ScheduleResult("Notifications are off. Reminder not scheduled.", failed = true)
    val wait = Duration.between(Instant.now(), at.atZone(ZoneId.systemDefault()).toInstant())
    if (wait.isNegative || wait.isZero) return ScheduleResult("Time has passed. Reminder not scheduled.", failed = true)
    val request = OneTimeWorkRequestBuilder<AssistantReminderWorker>()
        .setInputData(workDataOf("message" to message))
        .setInitialDelay(wait.toMillis(), TimeUnit.MILLISECONDS).build()
    val manager = WorkManager.getInstance(this)
    val key = reminderKey(message, at)
    manager.enqueueUniqueWork(key, ExistingWorkPolicy.KEEP, request).result.get()
    val active = manager.getWorkInfosForUniqueWork(key).get().filterNot { it.state.isFinished }
    active.firstOrNull()?.let { work ->
        NotesDb.open(this).reminders().record(ScheduledReminder(work.id.toString(), message,
            at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()))
    }
    return when {
        active.any { it.id == request.id } -> ScheduleResult("Reminder scheduled for $at", created = true)
        active.isNotEmpty() -> ScheduleResult("Reminder already scheduled for $at")
        else -> ScheduleResult("Could not confirm reminder status.", failed = true)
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
