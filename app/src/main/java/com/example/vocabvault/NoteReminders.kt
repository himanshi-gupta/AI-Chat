package com.example.vocabvault

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter

private val display = DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm")
private fun Long.local() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDateTime()

@Composable
internal fun NoteReminders(note: Note, enabled: Boolean = true, change: (NoteAction?, NoteAction?) -> Unit) {
    val items = remember(note) { note.actions() }
    var editing by remember { mutableStateOf<NoteAction?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        if (items.isNotEmpty()) Text("Tasks & reminders", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { editing = NoteAction("") }, enabled = enabled) {
            Text(if (items.isEmpty()) "+ Add reminder" else "+ Add")
        }
    }
    items.forEach { item ->
        OutlinedCard(enabled = enabled, onClick = { editing = item }, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
                Checkbox(item.done, enabled = enabled, onCheckedChange = {
                    change(item, item.copy(done = it, alarm = null))
                })
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    Text(item.title)
                    val summary = when {
                        item.done -> "Done"
                        item.alarm != null -> "Reminder · " + item.alarm.local().format(display)
                        else -> listOfNotNull(item.date, item.time, "Set reminder").joinToString(" · ")
                    }
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Text("Edit", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    editing?.let { draft ->
        val old = items.find { it.id == draft.id }
        ReminderEditor(draft, old != null, { editing = null }) { next ->
            change(old, next)
            editing = null
        }
    }
}

@Composable
private fun ReminderEditor(item: NoteAction, existing: Boolean, dismiss: () -> Unit, save: (NoteAction?) -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(item.title) }
    var alarm by remember { mutableStateOf(item.alarm) }
    var error by remember { mutableStateOf<String?>(null) }
    var precision by remember { mutableStateOf(context.precise()) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        precision = context.precise()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        when {
            !it || !context.notificationsReady() ->
                error = "Notifications are disabled. Enable them in Settings or clear the reminder."
            (alarm ?: 0L) <= System.currentTimeMillis() -> error = "Choose a future time."
            else -> save(item.copy(title = title.trim(), alarm = alarm, done = false))
        }
    }
    val event = item.date?.let { LocalDate.parse(it) }
    val time = item.time?.let { LocalTime.parse(it) }
    fun choose() {
        val base = alarm?.local() ?: LocalDateTime.of(event ?: LocalDate.now(), time ?: LocalTime.of(9, 0))
        DatePickerDialog(context, { _, y, m, d ->
            TimePickerDialog(context, { _, h, min ->
                alarm = LocalDateTime.of(y, m+1, d, h, min).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                error = null
            }, base.hour, base.minute, false).show()
        }, base.year, base.monthValue - 1, base.dayOfMonth).show()
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text(if (existing) "Edit task" else "New task") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Task") }, singleLine = true)
                if (event != null || time != null) Text("From photo · " + listOfNotNull(event, time).joinToString(" "))
                if (event != null && time != null) TextButton(onClick = {
                    alarm = event.atTime(time).minusMinutes(30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    error = null
                }) { Text("30 minutes before") }
                OutlinedButton(onClick = ::choose) { Text(alarm?.local()?.format(display) ?: "Choose reminder date and time") }
                if (alarm != null) {
                    Text("Phone time · ${ZoneId.systemDefault()}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { alarm = null; error = null }) { Text("Clear reminder") }
                    if (!precision && Build.VERSION.SDK_INT >= 31) {
                        Text("Android may delay this alert without exact alarm access.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            runCatching { settings.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:${context.packageName}"))) }.onFailure { error = "Open Alarms & reminders in Settings." }
                        }) { Text("Allow exact alarms") }
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    if (alarm != null && !context.notificationsReady()) TextButton(onClick = {
                        settings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }) { Text("Notification settings") }
                }
                if (existing) TextButton(onClick = { save(null) }) { Text("Remove task", color = MaterialTheme.colorScheme.error) }
            }
        }, confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = {
                val at = alarm
                when {
                    at != null && at <= System.currentTimeMillis() -> error = "Choose a future time."
                    at != null && !context.notificationsReady() -> {
                        if (Build.VERSION.SDK_INT >= 33) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        else error = "Enable notifications or clear the reminder."
                    }
                    else -> save(item.copy(title = title.trim(), alarm = at, done = at == null && item.done))
                }
            }) { Text("Apply") }
        }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}
