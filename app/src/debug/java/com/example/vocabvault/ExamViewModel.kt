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

    fun lastAnswers(): List<Mark> {
        if (!file.exists()) return emptyList()
        val line = file.useLines { it.lastOrNull(String::isNotBlank) } ?: return emptyList()
        val entries = JSONObject(line).optJSONArray("answers") ?: return emptyList()
        val cases = (examCases + extraCases).associateBy { it.question }
        return List(entries.length()) { i ->
            val item = entries.getJSONObject(i)
            Mark(cases.getValue(item.getString("question")), item.getString("reply"),
                if (item.isNull("failure")) null else item.getString("failure"),
                answered = item.getBoolean("answered"), refused = item.getBoolean("refused"))
        }
    }

    fun save(row: ExamRecord, answers: List<Mark> = emptyList()) {
        val json = JSONObject().put("label", row.label).put("time", System.currentTimeMillis())
            .put("total", row.total).put("medianMs", row.median).put("score", row.passed.size)
            .put("passed", JSONArray(row.passed.toList()))
        json.put("answers", JSONArray(answers.map {
            JSONObject().put("question", it.case.question).put("reply", it.reply)
                .put("failure", it.failure).put("answered", it.answered).put("refused", it.refused)
        }))
        file.appendText("$json\n")
    }
}

internal class ExamViewModel(private val app: Application) : AndroidViewModel(app) {
    private val history = ExamHistory(File(app.noBackupFilesDir, "exam-history.jsonl"))
    private val data = MutableStateFlow(ExamState())
    val state = data.asStateFlow()
    private val judging = MutableStateFlow(JudgeState())
    val judge = judging.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = runCatching { history.read() }.getOrDefault(emptyList())
            val rows = runCatching { history.lastAnswers() }.getOrDefault(emptyList())
            judging.update { if (it.rows.isEmpty()) it.copy(rows = rows, label = saved.lastOrNull()?.label.orEmpty()) else it }
            data.update { if (it.history.isEmpty()) it.copy(history = saved) else it }
        }
    }

    fun stop() { job?.cancel() }

    fun run(label: String, k: Int, extra: Boolean) {
        if (data.value.busy || judging.value.busy) return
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
                        answerFromSources(q, selectSources(hits, notes, limit), feature = "Exam")
                    }
                } finally { db.close() }
                ensureActive()
                val record = ExamRecord("${label.trim().ifBlank { "Exam" }} · k=$k", cases.size,
                    rows.filter { it.failure == null }.map { it.case.question }.toSet(), medianTime(rows))
                val saved = history.read()
                history.save(record, rows)
                judging.update { JudgeState(mode = it.mode, refinement = it.refinement, checks = it.checks, rows = rows, label = record.label) }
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

    fun selectMode(mode: JudgeMode) {
        judging.update { if (it.busy || mode == it.mode) it else it.copy(
            mode = mode, checks = emptyList(), scores = emptyMap(), error = null) }
    }

    fun refine(value: String) {
        judging.update { if (it.busy || value == it.refinement) it else it.copy(
            refinement = value.take(500), checks = emptyList(), scores = emptyMap(), error = null) }
    }

    fun vote(question: String, pass: Boolean) {
        judging.update { if (it.busy || it.voted) it else it.copy(votes = it.votes + (question to pass)) }
    }

    fun evaluate(test: Boolean) {
        val before = judging.value
        if (before.busy || data.value.busy || !test && (!before.ready || !before.voted)) return
        judging.value = if (test) before.copy(checks = emptyList(), scores = emptyMap(),
            progress = "Testing 1 of 7", error = null)
        else before.copy(progress = "Grading answers…", error = null)
        job = viewModelScope.launch {
            try {
                val model = cloudJudge(before.mode, before.refinement)
                if (test) {
                    testJudge(model) { results ->
                        judging.update { it.copy(checks = results,
                            progress = "Testing ${(results.size + 1).coerceAtMost(7)} of 7") }
                    }
                } else {
                    judgeRows(before, model) { q, result ->
                        judging.update {
                            val scores = it.scores + (q to result)
                            it.copy(scores = scores, progress = "Graded ${scores.size} replies")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                judging.update { it.copy(error = "Judge unavailable · ${e.javaClass.simpleName}. Check internet, model access and quota, then retry.") }
            } finally {
                judging.update { it.copy(progress = null) }
            }
        }
    }
}
