package com.example.vocabvault

import android.app.NotificationManager
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDateTime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class AssistantDeliveryTest {
    @Test fun tasksAndNotification() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testAssistant") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = NotesDb.open(app).tasks()
        val task = AssistantTask("Test ${System.nanoTime()}", "2026-01-01")
        val id = dao.insert(task)
        assertTrue(id > 0)
        assertEquals(-1L, dao.insert(task.copy(title = task.title.uppercase())))
        dao.mark(id, true)
        assertTrue(dao.all().first().single { it.id == id }.done)
        val time = LocalDateTime.now().plusSeconds(12)
        assertTrue(app.scheduleAssistantReminder(task.title, time).startsWith("Reminder scheduled"))
        assertTrue(app.scheduleAssistantReminder(task.title, time).startsWith("Reminder already"))
        val manager = app.getSystemService(NotificationManager::class.java)!!
        withTimeout(60000L) {
            while (manager.activeNotifications.none { it.notification.extras.getString("android.text") == task.title }) delay(250)
        }
        assertEquals(1, manager.activeNotifications.count { it.notification.extras.getString("android.text") == task.title })
    }
}
