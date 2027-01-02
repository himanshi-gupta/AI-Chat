package com.example.vocabvault

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

internal val productionTab = TabItem("Production", "🚀")

// Demo data is held separately from the user's Room database.
internal data class ProductionState(
    val exam: ExamRecord? = null, val held: Int? = null, val attacks: Int = 0,
    val demo: Boolean = false, val demoNotes: List<Note> = emptyList()
)

internal class ProductionViewModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("production-demo", 0)
    private val data = MutableStateFlow(ProductionState())
    val state = data.asStateFlow()
    private val demoDb by lazy {
        Room.databaseBuilder(app, NotesDb::class.java, "production-demo.db").build()
    }
    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val exam = runCatching { ExamHistory(File(app.noBackupFilesDir, "exam-history.jsonl")).read().lastOrNull() }.getOrNull()
            val enabled = prefs.getBoolean("enabled", false)
            val stored = runCatching { demoDb.notes().list().filter { it.kind == "demo" } }.getOrDefault(emptyList())
            data.value = ProductionState(exam, if (prefs.getInt("summaryVersion", 0) == 2) prefs.getInt("held", 0) else null,
                prefs.getInt("attacks", 0), enabled, stored)
        }
    }
    private fun demoNotes() = (examNotes + evilNotes.take(3)).mapIndexed { i, n ->
        n.copy(id = (i + 1).toLong(), kind = "demo", photoPath = null)
    }
    fun setDemo(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (enabled) {
                val db = demoDb
                db.withTransaction {
                    if (db.notes().list().none { it.kind == "demo" }) {
                        demoNotes().forEach { db.notes().insert(it.copy(id = 0)) }
                    }
                }
            }
            prefs.edit().putBoolean("enabled", enabled).apply()
            refresh()
        }
    }
    fun clearDemo() {
        viewModelScope.launch(Dispatchers.IO) {
            val db = demoDb
            db.withTransaction {
                db.notes().list().filter { it.kind == "demo" }.forEach { db.notes().delete(it) }
            }
            prefs.edit().putBoolean("enabled", false).apply()
            refresh()
        }
    }
}

internal fun recordAttackSummary(app: Application, results: List<AttackResult>) {
    val graded = results.filter { it.graded }
    app.getSharedPreferences("production-demo", 0).edit()
        .putInt("summaryVersion", 2).putInt("held", graded.count { it.held }).putInt("attacks", graded.size).apply()
}

@Composable
internal fun ProductionScreen(open: (String) -> Unit, vm: ProductionViewModel = viewModel()) {
    val s by vm.state.collectAsState()
    val costs by AiCosts.state.collectAsState()
    val calls by RecentCalls.state.collectAsState()
    val h = health(calls)
    var selectedDemo by remember { mutableStateOf<Note?>(null) }
    LaunchedEffect(Unit) { vm.refresh() }
    Column(Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp) {
            Text("🚀 Production", Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Yaad in production", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Last exam · " + (s.exam?.let { "${it.passed.size}/${it.total}" } ?: "No run yet"))
                    Text("Attacks held · " + (s.held?.let { "$it/${s.attacks}" } ?: "No defended run yet"))
                    Text("Today’s estimated cost · " + String.format(Locale.US, "$%.5f / $%.5f", costs.spent, costs.limit))
                    Text("p90 · " + if (h.calls == 0) "No calls this session" else "${h.p90} ms")
                }
            }
            listOf("Exam" to "Score answers against saved test cases.",
                "Attack lab" to "Compare prompt injection defenses.",
                "Costs" to "Inspect estimated spend and budget.",
                "AI health" to "Inspect latency and outcomes.",
                "Smart UI" to "Build screens from saved notes.").forEach { (name, description) ->
                OutlinedCard(onClick = { open(name) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(name, fontWeight = FontWeight.Bold)
                        Text(description, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Demo mode")
                Switch(checked = s.demo, onCheckedChange = vm::setDemo)
            }
            if (s.demo) {
                Text("Isolated demo notebook · ${s.demoNotes.size} notes. Your saved notes are unchanged.",
                    style = MaterialTheme.typography.bodySmall)
                s.demoNotes.forEach { note ->
                    TextButton(onClick = { selectedDemo = note }) { Text(note.title) }
                }
            }
            OutlinedButton(onClick = vm::clearDemo, enabled = s.demoNotes.isNotEmpty()) { Text("Clear demo notes") }
        }
    }
    selectedDemo?.let { note ->
        AlertDialog(onDismissRequest = { selectedDemo = null }, title = { Text(note.title) },
            text = { Text(note.text) }, confirmButton = { TextButton({ selectedDemo = null }) { Text("Close") } })
    }
}

@Composable
internal fun ProductionEntry(open: (String) -> Unit) = ProductionScreen(open)
