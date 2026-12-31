package com.example.vocabvault

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDateTime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*

internal class GoalsViewModel(private val app: Application) : AndroidViewModel(app) {
    private val data = MutableStateFlow(GoalState())
    val state = data.asStateFlow()
    val memory = GoalMemory(app)
    val gate = ApprovalGate()
    internal var noteWarning by mutableStateOf(false)
    var permissionRequest: ApprovalGate.Request? = null
    private var job: Job? = null

    fun start(goal: String, voice: Boolean = false) {
        if (data.value.running || goal.isBlank()) return
        noteWarning = false
        data.value = GoalState(goal = goal, running = true, voice = voice)
        job = viewModelScope.launch {
            try {
                val brain = geminiBrain(goal, memory.facts.value, voice)
                GoalAgent(brain, ::execute).run(data)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { data.update { it.copy(running = false, summary = "Could not start Gemini.") } }
        }
    }

    fun stop() { job?.cancel() }

    internal suspend fun execute(call: GoalCall): Outcome {
        if (call.name == "makePlan") {
            val steps = (call.args["steps"] as? JsonArray)?.map {
                (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim().orEmpty()
            }.orEmpty()
            if (steps.size !in 2..5 || steps.any { it.isEmpty() || it.length > 200 })
                return status("Supply 2 to 5 short steps.", failed = true)
            return status("Plan ready")
        }
        if (call.name == "getCommitments") return withContext(Dispatchers.IO) { commitments(app, call) }
        if (call.name == "listTasks") {
            val tasks = NotesDb.open(app).tasks().all().first().filterNot { it.done }
            return Outcome("${tasks.size} open tasks", buildJsonObject {
                putJsonArray("tasks") {
                    tasks.forEach { t -> addJsonObject { put("title", t.title); put("due", t.due) } }
                }
            })
        }
        val action = if (call.name == "remember") {
            val fact = (call.args["fact"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            if (fact.length !in 1..200 || fact.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() })
                return status("Provide one short preference.", failed = true)
            AssistantAction.Remember(fact)
        } else parseAction(call.name, call.args, LocalDateTime.now())
        if (action is AssistantAction.Search) {
            val result = performAction(app, action)
            if (looksLikeOrders(result.data.toString())) noteWarning = true
            return result
        }
        if (!gate.allow(action)) return status("Declined · ${action.description}", failed = true)
        currentCoroutineContext().ensureActive()
        data.update { it.copy(approvals = it.approvals + 1) }
        // Finish a confirmed write and record its outcome even when Stop arrives mid-write.
        return withContext(NonCancellable) {
            if (action is AssistantAction.Remember) {
                val facts = memory.facts.value
                if (action.fact in facts) status("Preference already saved")
                else {
                    memory.save(facts + action.fact)
                    status("Remembered · ${action.fact}" + if (facts.size == 20) " (oldest preference removed)" else "", changed = true)
                }
            } else performAction(app, action)
        }
    }
}

@Composable
internal fun GoalsScreen(vm: GoalsViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    val state by vm.state.collectAsState()
    val facts by vm.memory.facts.collectAsState()
    var memory by rememberSaveable { mutableStateOf(false) }
    var clear by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(memory) { memory = false }
    Column(Modifier.fillMaxSize().imePadding()) {
        Surface(tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (memory) "Goal memory" else "🎯 Goals", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (state.running) TextButton(onClick = vm::stop) { Text("Stop", color = MaterialTheme.colorScheme.error) }
                else TextButton(onClick = { memory = !memory }) { Text(if (memory) "Goals" else "Memory (${facts.size})") }
            }
        }
        if (memory) {
            if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("Forget all preferences?") },
                confirmButton = { TextButton(onClick = { vm.memory.save(emptyList()); clear = false }) { Text("Forget everything") } },
                dismissButton = { TextButton(onClick = { clear = false }) { Text("Cancel") } })
            LazyColumn(contentPadding = PaddingValues(16.dp)) {
                item { Text("The latest 20 approved preferences are saved on this device and sent to Gemini with each new goal.") }
                items(facts) { fact ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fact, Modifier.weight(1f))
                        TextButton(onClick = { vm.memory.save(facts - fact) }) { Text("Forget") }
                    }
                }
                item {
                    if (facts.isEmpty()) Text("No preferences saved yet.", Modifier.padding(vertical = 12.dp))
                    else TextButton(onClick = { clear = true }) { Text("Forget everything") }
                }
            }
            return@Column
        }
        if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth())
        val list = rememberLazyListState()
        LaunchedEffect(state.lines.size, state.summary) {
            if (state.lines.isNotEmpty()) list.scrollToItem(state.lines.size)
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.goal.isEmpty()) item {
                Text("Give Yaad a goal", style = MaterialTheme.typography.titleLarge)
                listOf("Plan my week from my notes", "Make sure I don’t miss any bill this month",
                    "Remember that I prefer reminders at 8 AM").forEach { text ->
                    SuggestionChip(onClick = { draft = text }, label = { Text(text) })
                }
            } else item { Text(state.goal, fontWeight = FontWeight.Bold) }
            items(state.lines) { line ->
                Text((if (line.failed) "⚠ " else "• ") + line.label,
                    color = if (line.failed) Color(0xFFB47700) else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
            }
            state.summary?.let { summary ->
                item {
                    GoalCard("Summary", remember(summary) { formatGoalSummary(summary) })
                    AnswerFeedbackButtons("Goals", state.goal + summary)
                }
                item { GoalCard("What really changed", AnnotatedString(state.changes.joinToString("\n").ifBlank { "Nothing was changed" })) }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (state.goal.isNotEmpty()) Text("${state.steps} steps · ${state.tokens} tokens · ${state.approvals} approvals",
                style = MaterialTheme.typography.labelMedium)
            GoalApproval(vm)
            if (!state.running) {
                Text("Gemini receives your goal, saved preferences and matching note text, reminders and open tasks.",
                    style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(draft, { draft = it.take(1000) }, Modifier.weight(1f), maxLines = 3,
                        label = { Text("What do you want done?") })
                    Button(enabled = draft.isNotBlank(), onClick = {
                        keyboard?.hide()
                        vm.start(draft.trim())
                        draft = ""
                    }) { Text("Start") }
                }
            }
        }
    }
}

@Composable
private fun GoalCard(title: String, body: AnnotatedString) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(body)
        }
    }
}

internal fun formatGoalSummary(raw: String) = buildAnnotatedString {
    val bold = SpanStyle(fontWeight = FontWeight.Bold)
    val heading = Regex("^#{1,6} +")
    val bullet = Regex("^[-*] +")
    raw.lines().forEachIndexed { index, line ->
        if (index > 0) append("\n")
        val text = line.trimStart()
        if (text == "---") return@forEachIndexed
        val title = heading.containsMatchIn(text)
        val body = text.replaceFirst(heading, "").replaceFirst(bullet, "• ")
        body.split("**").forEachIndexed { part, value ->
            if (title || part % 2 == 1) withStyle(bold) { append(value) }
            else append(value)
        }
    }
}

@Composable
internal fun GoalApproval(vm: GoalsViewModel) {
    val pending by vm.gate.pending.collectAsState()
    val facts by vm.memory.facts.collectAsState()
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        val approved = vm.permissionRequest
        vm.permissionRequest = null
        if (approved != null && approved === vm.gate.pending.value) approved.answer.complete(true)
    }
    pending?.let { req ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                if (vm.noteWarning) Text("Careful: a note read during this request contained possible instructions. Review this action closely.",
                    color = MaterialTheme.colorScheme.error)
                Text(req.action.description, fontWeight = FontWeight.Bold)
                if (req.action is AssistantAction.Remember && facts.size == 20 && req.action.fact !in facts)
                    Text("This replaces your oldest preference.")
                if (req.action is AssistantAction.Remind) Text("Local time · Android may delay delivery.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { req.answer.complete(false) }) { Text("Don't allow") }
                    Button(onClick = {
                        if (req.action is AssistantAction.Remind && Build.VERSION.SDK_INT >= 33 &&
                            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            vm.permissionRequest = req
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else req.answer.complete(true)
                    }) { Text("Allow") }
                }
            }
        }
    }
}
