package com.example.vocabvault

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.system.measureNanoTime

private val cutoffs = listOf(1, 3, 5)
internal data class SearchReport(val mode: SearchMode, val ranks: Map<SearchTest, Int?>, val ms: Double) {
    fun missed(k: Int) = ranks.filterValues { it == null || it > k }.keys.toList()
}
internal data class Results(val hits: List<SearchHit> = emptyList(), val message: String? = null)

internal class SearchViewModel(private val app: Application) : AndroidViewModel(app) {
    private val dao = NotesDb.open(app).search()
    val tests = dao.tests().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val query = MutableStateFlow("")
    val mode = MutableStateFlow(SearchMode.Both)
    val size = MutableStateFlow(app.chunkSize())
    val reports = MutableStateFlow<List<SearchReport>>(emptyList())
    val running = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val work = WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(INDEX_WORK)
        .map { jobs -> when {
            jobs.any { !it.state.isFinished } -> "Indexing your notes…"
            jobs.any { it.state == WorkInfo.State.FAILED } -> "Indexing failed. Check the model and free space."
            else -> null
        } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "Checking index…")

    @OptIn(ExperimentalCoroutinesApi::class)
    val results = combine(query, mode, work) { q, m, w -> Triple(q.trim(), m, w) }
        .transformLatest { (q, m, w) ->
            if (q.isEmpty() || (m != SearchMode.Words && w != null)) {
                emit(Results())
            } else {
                emit(Results(message = "Searching…"))
                delay(300)
                val result = try {
                    val hits = app.searchNotes(q, m)
                    Results(hits, if (hits.isEmpty()) "Nothing close to that. Try other words." else null)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { Results(message = "Check EmbeddingGemma in Model Setup or try Words.") }
                emit(result)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0, replayExpirationMillis = 0), Results())

    init {
        viewModelScope.launch {
            dao.tests().distinctUntilChanged().collect { reports.value = emptyList() }
        }
    }

    fun hasModel() = Embedder.file(app) != null
    fun rebuild(chars: Int) {
        reports.value = emptyList()
        app.getSharedPreferences("search", 0).edit().putInt("size", chars).apply()
        size.value = chars
        app.indexSoon(true)
    }

    fun change(test: SearchTest) {
        reports.value = emptyList()
        viewModelScope.launch {
            if (test.id == 0L) dao.add(test) else dao.delete(test)
        }
    }

    fun benchmark() {
        val cases = tests.value
        if (cases.isEmpty() || running.value) return
        running.value = true
        error.value = null
        reports.value = emptyList()
        viewModelScope.launch {
            try {
                app.searchNotes(cases.first().question, SearchMode.Both)
                reports.value = SearchMode.entries.map { method ->
                    val ranks = mutableMapOf<SearchTest, Int?>()
                    val elapsed = measureNanoTime {
                        for (test in cases) {
                            val index = app.searchNotes(test.question, method).indexOfFirst { it.id == test.noteId }
                            ranks[test] = if (index < 0) null else index + 1
                        }
                    }
                    SearchReport(method, ranks, elapsed / 1e6 / cases.size)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error.value = "Search test failed. Check the model and rebuild the index." }
            finally { running.value = false }
        }
    }
}

@Composable
internal fun YaadSearch(notes: List<Note>, close: () -> Unit, open: (Long) -> Unit,
    vm: SearchViewModel = viewModel()) {
    var testing by rememberSaveable { mutableStateOf(false) }
    val work by vm.work.collectAsState()
    val query by vm.query.collectAsState()
    val mode by vm.mode.collectAsState()
    val result by vm.results.collectAsState()
    val running by vm.running.collectAsState()
    val ready = vm.hasModel()
    LaunchedEffect(Unit) {
        if (vm.hasModel() && !running) vm.getApplication<Application>().indexSoon()
        if (!vm.hasModel()) vm.mode.value = SearchMode.Words
    }
    fun back() { if (testing) testing = false else close() }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().imePadding()) {
        Surface(tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (testing) "Test my search" else "Search Yaad", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = { back() }) { Text(if (testing) "Search" else "All notes") }
            }
        }
        if (!ready) Text("Download EmbeddingGemma 2 in Model Setup for meaning search. Use Words without it.", Modifier.padding(12.dp))
        if (ready && work != null) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(work.orEmpty(), Modifier.weight(1f))
            if (work?.contains("failed") == true) TextButton(onClick = { vm.rebuild(vm.size.value) }) { Text("Retry") }
        }
        if (testing) {
            SearchTests(vm, notes, ready && work == null)
        } else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                OutlinedTextField(query, { vm.query.value = it.take(500) }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("Search saved notes") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SearchMode.entries.forEach { method ->
                        FilterChip(mode == method, { vm.mode.value = method }, { Text(method.name) }, enabled = ready || method == SearchMode.Words)
                    }
                }
                TextButton(onClick = { testing = true }) { Text("Test my search") }
                if (notes.isEmpty()) Text("Save a note in Yaad to start searching.")
                else if (ready || mode == SearchMode.Words) result.message?.let { Text(it) }
            }
            items(result.hits, key = { it.id }) { hit ->
                val note = notes.find { it.id == hit.id } ?: return@items
                OutlinedCard(onClick = { open(hit.id) }) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(note.title, fontWeight = FontWeight.Bold)
                        Text(hit.matchedDate ?: note.date ?: java.text.DateFormat.getDateInstance().format(java.util.Date(note.createdAt)),
                            style = MaterialTheme.typography.labelMedium)
                        Text(excerpt(hit.passage, query), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        val score = hit.score?.let { "Meaning %.2f · ".format(it) }.orEmpty()
                        Text("$score${hit.words} matching words", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchTests(vm: SearchViewModel, notes: List<Note>, ready: Boolean) {
    val tests by vm.tests.collectAsState()
    val reports by vm.reports.collectAsState()
    val running by vm.running.collectAsState()
    val error by vm.error.collectAsState()
    val size by vm.size.collectAsState()
    var question by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var expanded by remember { mutableStateOf(false) }
    fun title(id: Long) = notes.find { it.id == id }?.title ?: "Missing note"
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Passage size · characters", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(200, 600, 1500).forEach { chars ->
                    FilterChip(size == chars, { vm.rebuild(chars) }, { Text("$chars") }, enabled = !running && ready)
                }
            }
            Text("Changing size rebuilds the index. Try 10 questions across at least 15 notes.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(question, { question = it.take(500) }, Modifier.fillMaxWidth(), label = { Text("Test question") })
            Box {
                TextButton(onClick = { expanded = true }, enabled = notes.isNotEmpty()) {
                    Text(selected?.let { title(it) } ?: "Choose the correct note ▾")
                }
                DropdownMenu(expanded, { expanded = false }) {
                    notes.forEach { note ->
                        DropdownMenuItem(text = { Text("${note.title} · #${note.id}") }, onClick = {
                            selected = note.id
                            expanded = false
                        })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !running && selected != null && question.isNotBlank(),
                    onClick = {
                        vm.change(SearchTest(question.trim(), requireNotNull(selected)))
                        question = ""
                        selected = null
                    }) { Text("Save question") }
                Button(enabled = ready && !running && tests.isNotEmpty(), onClick = vm::benchmark) {
                    Text(if (running) "Running…" else "Run (${tests.size})")
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        if (reports.isNotEmpty()) item {
            var details by remember(reports) { mutableStateOf<Pair<SearchReport, Int>?>(null) }
            Text("Recall", fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth()) {
                Text("Method", Modifier.weight(1.5f), style = MaterialTheme.typography.labelMedium)
                cutoffs.forEach { Text("@$it", Modifier.weight(1f), textAlign = TextAlign.Center) }
                Text("Time (ms)", Modifier.weight(1.4f), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
            }
            reports.forEach { row ->
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.mode.name, Modifier.weight(1.5f), style = MaterialTheme.typography.bodyMedium)
                    cutoffs.forEach { k ->
                        val total = row.ranks.size
                        val hits = total - row.missed(k).size
                        val incomplete = hits < total
                        val cell = Modifier.weight(1f).heightIn(min = 48.dp)
                        Box(if (incomplete) cell.clickable(onClickLabel = "Show missed questions for ${row.mode} at $k") {
                            details = row to k
                        } else cell, contentAlignment = Alignment.Center) {
                            Text("$hits/$total", color = if (incomplete) MaterialTheme.colorScheme.error else LocalContentColor.current,
                                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text("%.1f".format(row.ms), Modifier.weight(1.4f), textAlign = TextAlign.End)
                }
            }
            details?.let { (row, k) ->
                AlertDialog(onDismissRequest = { details = null },
                    title = { Text("${row.mode} · Missed at @$k") },
                    text = {
                        LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(row.missed(k)) { test ->
                                Column {
                                    Text(test.question, fontWeight = FontWeight.SemiBold)
                                    val rank = row.ranks[test]?.let { "Rank $it" } ?: "Outside top 5"
                                    Text("${title(test.noteId)} · $rank", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { details = null }) { Text("Close") } })
            }
        }
        items(tests, key = { it.id }) { test ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(test.question)
                    Text(title(test.noteId), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(enabled = !running, onClick = { vm.change(test) }) { Text("Remove") }
            }
        }
    }
}
