package com.example.vocabvault

import android.app.NotificationManager
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ReminderDeliveryTest {
    @Test fun scheduledNotificationAndActions() = runBlocking {
        // Only run on a disposable test installation with notifications enabled.
        assumeTrue(InstrumentationRegistry.getArguments().getString("testReminders") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.notificationsReady())
        val manager = context.getSystemService(NotificationManager::class.java)!!
        val dao = NotesDb.open(context).notes()
        val id = dao.insert(Note(kind = "other", title = "Reminder test", text = "Example",
            date = null, amount = null, todos = ""))
        val task = NoteAction("Test alert", alarm = System.currentTimeMillis() + 4000)
        context.editAction(id, null, task)
        val notification = withTimeout(90000L) {
            while (manager.activeNotifications.none { it.tag == task.id }) delay(250)
            manager.activeNotifications.single { it.tag == task.id }.notification
        }
        assertNotNull(notification.contentIntent)
        assertEquals(2, notification.actions.size)
        notification.actions[1].actionIntent.send()
        withTimeout(5000L) {
            while (dao.byId(id)!!.actions().single().alarm == task.alarm) delay(100)
        }
        val snoozed = dao.byId(id)!!.actions().single()
        assertTrue(snoozed.alarm!! - System.currentTimeMillis() in 590000L..600000L)
        // An action from the previous notification cannot change the new alarm.
        notification.actions[0].actionIntent.send()
        delay(500)
        assertEquals(snoozed, dao.byId(id)!!.actions().single())
        context.editAction(id, snoozed, snoozed.copy(done = true, alarm = null))
        assertTrue(dao.byId(id)!!.actions().single().done)
        assertNull(dao.byId(id)!!.actions().single().alarm)
    }
}
