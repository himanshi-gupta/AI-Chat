package com.example.vocabvault

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import androidx.activity.compose.BackHandler
import androidx.work.WorkManager
import androidx.compose.ui.res.painterResource
import java.util.UUID
import java.util.Date
import java.text.DateFormat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class AssistantLine(val text: String, val user: Boolean = false, val trace: Boolean = false)

internal class AssistantViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = NotesDb.open(app).tasks()
    val tasks = dao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val manager = WorkManager.getInstance(app)
    private val reminderDao = NotesDb.open(app).reminders()
    private val work = manager.getWorkInfosByTagFlow(AssistantReminderWorker::class.java.name)
    val reminders = combine(work, reminderDao.observe()) { jobs, rows ->
        val saved = rows.associateBy { it.workId }
        val finished = jobs.filter { it.state.isFinished }.map { it.id.toString() }.filter { it in saved }
        finished.chunked(500).forEach { reminderDao.remove(it) }
        jobs.filterNot { it.state.isFinished }.map { job ->
            val id = job.id.toString()
            saved[id] ?: ScheduledReminder(id, "Earlier reminder · title unavailable", job.nextScheduleTimeMillis)
        }.sortedBy { it.scheduledAt }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun cancelReminder(id: String) {
        manager.cancelWorkById(UUID.fromString(id))
    }

    val gate = ApprovalGate()
    var permissionRequest: ApprovalGate.Request? = null
    val messages = MutableStateFlow<List<AssistantLine>>(emptyList())
    val busy = MutableStateFlow(false)
    private val runner = AssistantRunner(app, gate) { messages.value += AssistantLine(it, trace = true) }

    fun mark(task: AssistantTask, done: Boolean) {
        viewModelScope.launch { dao.mark(task.id, done) }
    }

    fun send(text: String) {
        if (busy.value || text.isBlank()) return
        busy.value = true
        messages.value += AssistantLine(text, user = true)
        viewModelScope.launch {
            try {
                val response = runner.ask(text)
                messages.value += AssistantLine(response)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                messages.value += AssistantLine("Couldn't get Gemini's reply. Check the activity above before retrying.")
            } finally { busy.value = false }
        }
    }
}

@Composable
internal fun AssistantScreen(vm: AssistantViewModel = viewModel()) {
    val messages by vm.messages.collectAsState()
    val request by vm.gate.pending.collectAsState()
    val busy by vm.busy.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val reminders by vm.reminders.collectAsState()
    var page by rememberSaveable { mutableStateOf("Assistant") }
    val showTasks = page == "Tasks"
    BackHandler(page != "Assistant") { page = "Assistant" }
    var draft by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // The user already approved. The runner checks the actual notification settings.
        val approved = vm.permissionRequest
        vm.permissionRequest = null
        if (approved != null && approved === vm.gate.pending.value) approved.answer.complete(true)
    }
    LaunchedEffect(request, messages.size, page) {
        if (request != null) page = "Assistant"
        if (page == "Assistant" && messages.isNotEmpty()) list.scrollToItem(messages.lastIndex)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Surface(tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (page == "Assistant") "✨ Assistant" else page, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (page == "Assistant") {
                    TextButton(enabled = request == null, onClick = { page = "Tasks" }) {
                        Text("Tasks (${tasks.count { !it.done }})")
                    }
                    TextButton(enabled = request == null, onClick = { page = "Reminders" }) {
                        Text("Reminders (${reminders.size})")
                    }
                } else TextButton(onClick = { page = "Assistant" }) { Text("Assistant") }
            }
        }
        if (page == "Reminders") {
            ReminderList(reminders, vm::cancelReminder)
            return@Column
        }
        if (showTasks) {
            LazyColumn(contentPadding = PaddingValues(12.dp)) {
                if (tasks.isEmpty()) item { Text("Ask the assistant to add your first task.") }
                items(tasks, key = { it.id }) { task ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(task.done, { vm.mark(task, it) })
                        Column {
                            Text(task.title)
                            task.due?.let { due ->
                                val overdue = !task.done && LocalDate.parse(due).isBefore(LocalDate.now())
                                Text(if (overdue) "Overdue · $due" else due,
                                    color = if (overdue) MaterialTheme.colorScheme.error else LocalContentColor.current)
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
            return@Column
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (messages.isEmpty()) item {
                Text("Try a request", style = MaterialTheme.typography.titleMedium)
                listOf("What bills do I have?", "Add a task to call the plumber",
                    "Remind me to pay rent tomorrow at 9 AM").forEach { example ->
                    SuggestionChip(onClick = { draft = example }, label = { Text(example) })
                }
            }
            items(messages) { line ->
                if (line.trace) Text(line.text, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (line.user) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Text(line.text, Modifier.padding(12.dp))
                } else {
                    Text(line.text)
                    AnswerFeedbackButtons("Assistant", line.text)
                }
            }
        }
        if (busy && request == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            request?.let { pending ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(pending.action.description, fontWeight = FontWeight.Bold)
                        if (pending.action is AssistantAction.Remind) Text("Local time · Android may delay delivery.",
                            style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { pending.answer.complete(false) }) { Text("Don't allow") }
                            Button(onClick = {
                                if (pending.action is AssistantAction.Remind && Build.VERSION.SDK_INT >= 33 &&
                                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                    vm.permissionRequest = pending
                                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else pending.answer.complete(true)
                            }) { Text("Allow") }
                        }
                    }
                }
            }
            Text("Gemini receives your request and any matching note passages. Each message starts a new request.",
                style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(draft, { draft = it.take(1000) }, Modifier.weight(1f), enabled = !busy,
                    maxLines = 3, label = { Text("Ask or add a task") })
                Button(enabled = !busy && draft.isNotBlank(), onClick = {
                    keyboard?.hide()
                    vm.send(draft.trim())
                    draft = ""
                }) { Text("Send") }
            }
        }
    }
}

@Composable
private fun ReminderList(rows: List<ScheduledReminder>, cancel: (String) -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    fun time(row: ScheduledReminder) = if (row.scheduledAt == Long.MAX_VALUE) "Time unavailable"
        else format.format(Date(row.scheduledAt))
    rows.find { it.workId == selected }?.let { row ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text("Cancel reminder?") },
            text = { Text("${row.message}\n${time(row)}") },
            confirmButton = { TextButton(onClick = { selected = null; cancel(row.workId) }) {
                Text("Cancel reminder", color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Keep") } })
    }
    LazyColumn(contentPadding = PaddingValues(16.dp)) {
        if (rows.isEmpty()) item { Text("No upcoming reminders from Assistant or Goals.") }
        items(rows, key = { it.workId }) { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.message, fontWeight = FontWeight.SemiBold)
                    Text(time(row), style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { selected = row.workId }) {
                    Icon(painterResource(R.drawable.ic_yaad_delete), "Cancel ${row.message}", tint = MaterialTheme.colorScheme.error)
                }
            }
            HorizontalDivider()
        }
    }
}
