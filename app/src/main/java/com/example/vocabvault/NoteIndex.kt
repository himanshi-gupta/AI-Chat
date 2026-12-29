package com.example.vocabvault

import android.content.Context
import androidx.room.*
import androidx.work.*
import java.nio.ByteBuffer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "chunks", primaryKeys = ["noteId", "position"])
data class SearchChunk(val noteId: Long, val position: Int, val passage: String,
    val vector: ByteArray, val version: String)

@Entity(tableName = "search_tests")
data class SearchTest(val question: String, val noteId: Long, @PrimaryKey(autoGenerate = true) val id: Long = 0)

@Dao
interface SearchDao {
    @Query("DELETE FROM search_tests WHERE noteId = :id") suspend fun removeTests(id: Long)
    @Query("SELECT * FROM chunks ORDER BY noteId, position") suspend fun chunks(): List<SearchChunk>
    @Query("SELECT DISTINCT noteId FROM chunks WHERE version = :version") suspend fun indexed(version: String): List<Long>
    @Query("DELETE FROM chunks WHERE version != :version") suspend fun clearOld(version: String)
    @Query("DELETE FROM chunks WHERE noteId = :id") suspend fun remove(id: Long)
    @Insert suspend fun insert(rows: List<SearchChunk>)
    @Transaction suspend fun replace(id: Long, rows: List<SearchChunk>) {
        remove(id)
        insert(rows)
    }
    @Query("SELECT * FROM search_tests ORDER BY id") fun tests(): Flow<List<SearchTest>>
    @Insert suspend fun add(test: SearchTest)
    @Delete suspend fun delete(test: SearchTest)
}

internal fun chunkText(text: String, maxChars: Int = 600, overlap: Int = 100): List<String> {
    require(maxChars > 0 && overlap in 0 until maxChars)
    val clean = text.trim()
    return buildList {
        var start = 0
        while (start < clean.length) {
            var end = minOf(start + maxChars, clean.length)
            if (end < clean.length) {
                val window = clean.substring(start, end)
                for (separator in listOf("\n\n", "\n", ". ", " ")) {
                    val cut = window.lastIndexOf(separator) + separator.length
                    if (cut > maxOf(maxChars / 2, overlap)) {
                        end = start + cut
                        break
                    }
                }
            }
            clean.substring(start, end).trim().takeIf { it.isNotEmpty() }?.let { add(it) }
            if (end == clean.length) break
            start = end - overlap
        }
    }
}

internal fun Note.searchText() = buildString {
    appendLine(title)
    appendLine(text)
    appendLine(todos)
    date?.let { appendLine(it) }
    amount?.let { appendLine(it) }
    details.forEach { appendLine("${it.key} ${it.value}") }
}

internal fun FloatArray.packVector() = ByteBuffer.allocate(size * 4).also {
    it.asFloatBuffer().put(this)
}.array()

internal fun ByteArray.readVector() = FloatArray(size / 4).also {
    ByteBuffer.wrap(this).asFloatBuffer().get(it)
}

internal const val INDEX_WORK = "yaad-index"
internal fun Context.chunkSize() = getSharedPreferences("search", 0).getInt("size", 600)
internal fun Context.indexVersion(size: Int): String? = Embedder.file(this)?.let {
    "$size:${it.name}:${it.length()}:${it.lastModified()}"
}

internal fun Context.indexSoon(rebuild: Boolean = false) {
    WorkManager.getInstance(this).enqueueUniqueWork(INDEX_WORK,
        if (rebuild) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE,
        OneTimeWorkRequestBuilder<NoteIndexWorker>().build())
}

class NoteIndexWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        NotesDb.open(app).notes().indexMissingDates()
        val size = app.chunkSize()
        val version = app.indexVersion(size) ?: return Result.success()
        val db = NotesDb.open(app)
        val dao = db.search()
        return try {
            dao.clearOld(version)
            val done = dao.indexed(version).toSet()
            for (note in db.notes().list()) {
                if (note.id in done) continue
                val rows = chunkText(note.searchText(), size).mapIndexed { i, part ->
                    val vector = Embedder.forDocument(app, note.title, part)
                    SearchChunk(note.id, i, part, vector.packVector(), version)
                }
                currentCoroutineContext().ensureActive()
                check(app.indexVersion(app.chunkSize()) == version)
                db.withTransaction {
                    if (db.notes().byId(note.id)?.searchText() == note.searchText()) dao.replace(note.id, rows)
                }
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure()
        }
    }


}

internal enum class SearchMode { Words, Meaning, Both }
internal data class SearchHit(val id: Long, val passage: String, val score: Float?, val words: Int, val matchedDate: String? = null)
private val stop = "the and for are was what when where which who how does did can you your have has this that with from about there is a an of to my".split(" ").toSet()
private val tokens = Regex("[\\p{L}\\p{M}\\p{N}]+")
internal fun terms(text: String) = tokens.findAll(text.lowercase()).map { it.value }.filterNot { it in stop }.toSet()

internal fun excerpt(text: String, query: String): String {
    val wanted = terms(query)
    val match = tokens.findAll(text).firstOrNull { it.value.lowercase() in wanted }
    val start = ((match?.range?.first ?: 0) - 35).coerceAtLeast(0)
    return (if (start > 0) "…" else "") + text.drop(start).trim().replace(Regex("\\s+"), " ")
}

internal fun ranked(hits: List<SearchHit>, mode: SearchMode): List<SearchHit> {
    val words = hits.filter { it.words > 0 || it.matchedDate != null }.sortedByDescending { it.words }.distinctBy { it.id }
    val meaning = hits.filter { it.score != null }.sortedByDescending { it.score }.distinctBy { it.id }
    return when (mode) {
        SearchMode.Words -> words
        SearchMode.Meaning -> meaning
        SearchMode.Both -> {
            val points = mutableMapOf<Long, Double>()
            val best = mutableMapOf<Long, SearchHit>()
            for (list in listOf(meaning, words)) list.take(20).forEachIndexed { i, hit ->
                points[hit.id] = points.getOrDefault(hit.id, 0.0) + 1.0 / (61 + i)
                if (hit.id !in best || hit.words > best.getValue(hit.id).words) best[hit.id] = hit
            }
            best.values.sortedByDescending { points[it.id] }
        }
    }.take(5)
}

internal suspend fun Context.searchNotes(query: String, mode: SearchMode, notebook: NotesDb? = null): List<SearchHit> =
    withContext(Dispatchers.Default) {
        val db = notebook ?: NotesDb.open(this@searchNotes)
        val wanted = terms(query)
        val dates = datesIn(query)
        if (dates.isNotEmpty()) {
            val matches = db.datedNotes(dates)
            if (matches.isEmpty()) return@withContext emptyList()
            val size = chunkSize()
            val version = indexVersion(size)
            val chunks = if (mode == SearchMode.Words || version == null) emptyMap()
                else db.search().chunks().filter { it.version == version }.groupBy { it.noteId }
            val vector = if (chunks.isEmpty()) null else Embedder.forQuery(this@searchNotes, query)
            val candidates = matches.map { (note, d) ->
                val parts = chunkText(note.searchText(), size)
                val part = parts.maxByOrNull { text ->
                    terms(text).count { it in wanted } + if (datesIn(text).any { it.matches(d) }) 2 else 0
                }.orEmpty()
                val stored = chunks[note.id]?.find { it.passage == part }
                val score = if (stored != null && vector != null) cosine(vector, stored.vector.readVector()) else null
                SearchHit(note.id, part, score, terms(part).count { it in wanted }, d.displayDate())
            }
            // A calendar match remains eligible even while its vector is being indexed.
            val partial = matches.filter { it.second.year == 0 }.map { it.first.id }.toSet()
            return@withContext candidates.groupBy { it.id in partial }.values.flatMap { group ->
                (ranked(group, mode) + group).distinctBy { it.id }
            }.take(5)
        }
        val vector = if (mode == SearchMode.Words) null else Embedder.forQuery(this@searchNotes, query)
        val version = indexVersion(chunkSize())
        val hits = mutableListOf<SearchHit>()
        fun add(id: Long, part: String, score: Float?) {
            ensureActive()
            hits += SearchHit(id, part, score, terms(part).count { it in wanted })
        }
        if (vector == null) {
            db.notes().list().forEach { note ->
                chunkText(note.searchText(), chunkSize()).forEach { add(note.id, it, null) }
            }
        } else {
            db.search().chunks().filter { it.version == version }.forEach {
                add(it.noteId, it.passage, cosine(vector, it.vector.readVector()))
            }
        }
        ranked(hits, mode)
    }
