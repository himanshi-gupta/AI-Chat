package com.example.vocabvault

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject

internal data class ExamRecord(val label: String, val total: Int, val passed: Set<String>, val median: Long)
internal data class ExamState(
    val busy: Boolean = false, val position: Int = 0, val total: Int = 20,
    val marks: List<Mark> = emptyList(), val history: List<ExamRecord> = emptyList(),
    val error: String? = null
)

internal fun medianTime(rows: List<Mark>): Long {
    val times = rows.map { it.ms }.sorted()
    return if (times.isEmpty()) 0 else (times[(times.size - 1) / 2] + times[times.size / 2]) / 2
}

internal fun regressions(rows: List<Mark>, before: Set<String>) =
    rows.filter { it.failure != null && it.case.question in before }

internal class ExamHistory(private val file: File) {
    fun read() = if (!file.exists()) emptyList() else file.useLines { lines ->
        lines.mapNotNull { line ->
            runCatching {
                val obj = JSONObject(line)
                val passed = obj.getJSONArray("passed")
                ExamRecord(obj.getString("label"), obj.getInt("total"),
                    (0 until passed.length()).map { passed.getString(it) }.toSet(), obj.getLong("medianMs"))
            }.getOrNull()
        }.toList()
    }

    fun save(row: ExamRecord) {
        val json = JSONObject().put("label", row.label).put("time", System.currentTimeMillis())
            .put("total", row.total).put("medianMs", row.median).put("score", row.passed.size)
            .put("passed", JSONArray(row.passed.toList()))
        file.appendText("$json\n")
    }
}

internal class ExamViewModel(private val app: Application) : AndroidViewModel(app) {
    private val history = ExamHistory(File(app.noBackupFilesDir, "exam-history.jsonl"))
    private val data = MutableStateFlow(ExamState())
    val state = data.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = runCatching { history.read() }.getOrDefault(emptyList())
            data.update { if (it.history.isEmpty()) it.copy(history = saved) else it }
        }
    }

    fun stop() { job?.cancel() }

    fun run(label: String, k: Int, extra: Boolean) {
        if (data.value.busy) return
        val cases = if (extra) examCases + extraCases else examCases
        data.value = ExamState(busy = true, total = cases.size, history = data.value.history)
        job = viewModelScope.launch(Dispatchers.IO) {
            try {
                val size = app.chunkSize()
                val version = app.indexVersion(size) ?: error("Install EmbeddingGemma 2 in Model Setup first.")
                val limit = app.getSharedPreferences("meaning", 0).getFloat("limit", .70f)
                val db = Room.inMemoryDatabaseBuilder(app, NotesDb::class.java).build()
                val rows = try {
                    for (note in examNotes) {
                        ensureActive()
                        val id = db.notes().insert(note)
                        db.search().insert(chunkText(note.searchText(), size).mapIndexed { i, part ->
                            val vector = Embedder.forDocument(app, note.title, part)
                            SearchChunk(id, i, part, vector.packVector(), version)
                        })
                    }
                    val notes = db.notes().list().associateBy { it.id }
                    takeExam(cases, progress = { n -> data.update { it.copy(position = n) } }) { q ->
                        check(app.indexVersion(app.chunkSize()) == version)
                        val hits = app.searchNotes(q, SearchMode.Both, db).take(k)
                        answerFromSources(q, selectSources(hits, notes, limit))
                    }
                } finally { db.close() }
                ensureActive()
                val record = ExamRecord("${label.trim().ifBlank { "Exam" }} · k=$k", cases.size,
                    rows.filter { it.failure == null }.map { it.case.question }.toSet(), medianTime(rows))
                val saved = history.read()
                history.save(record)
                data.value = ExamState(total = cases.size, marks = rows, history = saved + record)
            } catch (e: CancellationException) {
                data.update { it.copy(error = "Stopped. Partial results were not saved.") }
                throw e
            } catch (_: Exception) {
                data.update { it.copy(error = if (it.position == 0)
                    "Couldn't prepare the sample notes. Check EmbeddingGemma 2 in Model Setup."
                    else "Couldn't save the exam. Check device storage.") }
            } finally {
                data.update { it.copy(busy = false) }
            }
        }
    }
}
