package com.example.vocabvault

import androidx.room.withTransaction

import android.app.*
import android.content.*
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val CHANNEL = "yaad-reminders"
private const val FIRE = "yaad.fire"
private const val DONE = "yaad.done"
private const val SNOOZE = "yaad.snooze"
internal const val OPEN_NOTE = "com.example.vocabvault.OPEN_NOTE"
private val actionLock = Mutex()

internal fun Context.precise() = Build.VERSION.SDK_INT < 31 ||
    getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

internal fun Context.notificationsReady(): Boolean {
    val manager = getSystemService(NotificationManager::class.java) ?: return false
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "Yaad reminders", NotificationManager.IMPORTANCE_HIGH))
    return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

private fun Context.pending(noteId: Long, item: NoteAction, verb: String): PendingIntent {
    val intent = Intent(this, ReminderReceiver::class.java).apply {
        action = verb
        data = Uri.parse("yaad://task/$noteId/${item.id}/${item.alarm}")
    }
    return PendingIntent.getBroadcast(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
}

internal fun Context.schedule(noteId: Long, item: NoteAction) {
    val at = item.alarm ?: return
    if (item.done || at <= System.currentTimeMillis()) return
    val manager = getSystemService(AlarmManager::class.java) ?: return
    val operation = pending(noteId, item, FIRE)
    if (precise()) {
        try {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
            return
        } catch (_: SecurityException) { /* Access may have changed since the check. */ }
    }
    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
}

private fun Context.notifyTask(note: Note, item: NoteAction) {
    if (!notificationsReady()) return
    val open = Intent(this, MainActivity::class.java).apply {
        action = OPEN_NOTE
        data = Uri.parse("yaad://note/${note.id}")
        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    val notification = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setContentTitle(item.title).setContentText(note.title)
        .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
        .setAutoCancel(true)
        .addAction(0, "Done", pending(note.id, item, DONE))
        .addAction(0, "Snooze 10 min", pending(note.id, item, SNOOZE))
        .build()
    getSystemService(NotificationManager::class.java)?.notify(item.id, 1, notification)
}

private suspend fun Context.replaceAction(note: Note, old: NoteAction?, next: NoteAction?) {
    val items = note.actions().filterNot { it.id == old?.id }.toMutableList()
    if (next != null) items.add(if (old == null) items.size else note.actions().indexOf(old), next)
    if (next != null) schedule(note.id, next)
    val db = NotesDb.open(this)
    val updated = note.withActions(items)
    db.withTransaction {
        db.notes().update(updated)
        if (updated.todos != note.todos) db.search().remove(note.id)
    }
    if (updated.todos != note.todos) runCatching { indexSoon() }
    if (old != null) {
        if (old.alarm != null && old.alarm != next?.alarm)
            getSystemService(AlarmManager::class.java)?.cancel(pending(note.id, old, FIRE))
        getSystemService(NotificationManager::class.java)?.cancel(old.id, 1)
    }
}

internal suspend fun Context.editAction(noteId: Long, old: NoteAction?, next: NoteAction?) = actionLock.withLock {
    val note = NotesDb.open(this).notes().byId(noteId) ?: return@withLock
    if (old == null || old in note.actions()) replaceAction(note, old, next)
}

internal suspend fun Context.deleteSavedNote(id: Long): String? = actionLock.withLock {
    val db = NotesDb.open(this)
    val note = db.notes().byId(id) ?: return@withLock null
    db.withTransaction {
        db.search().removeTests(id)
        db.search().remove(id)
        db.notes().delete(note)
    }
    var failed = false
    note.actions().forEach { item ->
        runCatching {
            if (item.alarm != null) getSystemService(AlarmManager::class.java)?.cancel(pending(id, item, FIRE))
            getSystemService(NotificationManager::class.java)?.cancel(item.id, 1)
        }.onFailure { failed = true }
    }
    note.photoPath?.let { path ->
        val photo = java.io.File(path)
        if (photo.parentFile == java.io.File(filesDir, "yaad") && photo.exists() && !photo.delete()) failed = true
    }
    if (failed) "Note deleted, but some local files or reminders could not be cleared." else null
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                actionLock.withLock {
                    val dao = NotesDb.open(app).notes()
                    if (intent.action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) {
                        dao.list().forEach { note -> note.actions().forEach { app.schedule(note.id, it) } }
                        return@withLock
                    }
                    val path = intent.data?.pathSegments ?: return@withLock
                    if (path.size != 3) return@withLock
                    val note = dao.byId(path[0].toLongOrNull() ?: return@withLock) ?: return@withLock
                    val item = note.actions().find { !it.done && it.id == path[1] && it.alarm != null &&
                        it.alarm == path[2].toLongOrNull() } ?: return@withLock
                    when (intent.action) {
                        FIRE -> app.notifyTask(note, item)
                        DONE -> app.replaceAction(note, item, item.copy(done = true, alarm = null))
                        SNOOZE -> app.replaceAction(note, item, item.copy(alarm = System.currentTimeMillis() + 600_000))
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("Yaad", "Reminder delivery failed: ${e.javaClass.simpleName}")
            } finally { result.finish() }
        }
    }
}
