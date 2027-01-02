package com.example.vocabvault

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import org.json.JSONArray
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.LocalDate

data class NoteDetail(val key: String, val value: String)

class DetailConverter {
    @TypeConverter
    fun encode(fields: List<NoteDetail>): String = JSONArray().apply {
        fields.forEach { put(JSONObject().put("key", it.key).put("value", it.value)) }
    }.toString()

    @TypeConverter
    fun decode(json: String): List<NoteDetail> = parseDetails(JSONArray(json))
}

private fun parseDetails(array: JSONArray?): List<NoteDetail> = buildList {
    if (array == null) return@buildList
    for (i in 0 until array.length()) {
        val field = array.optJSONObject(i) ?: continue
        val key = (field.opt("key") as? String)?.trim() ?: continue
        val value = (field.opt("value") as? String)?.trim() ?: continue
        if (key.isBlank() || value.isBlank() || key.equals("null", true) || value.equals("null", true)) continue
        add(NoteDetail(key, value))
    }
}.distinct()

@Entity(tableName = "notes")
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String, val title: String, val text: String, val date: String?,
    val amount: Double?, val todos: String, val photoPath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "'[]'") val details: List<NoteDetail> = emptyList(),
    @ColumnInfo(defaultValue = "'[]'") val reminders: List<NoteAction> = emptyList()
)

@Dao
interface NoteDao {
    @Delete suspend fun delete(note: Note)
    @Update suspend fun updateRow(note: Note)
    @Insert suspend fun insertRow(note: Note): Long
    @Insert suspend fun saveDates(rows: List<NoteDate>)
    @Query("DELETE FROM note_dates WHERE noteId = :id") suspend fun clearDates(id: Long)
    @Query("SELECT * FROM note_dates WHERE month IN (:months)") suspend fun dates(months: List<Int>): List<NoteDate>
    @Query("SELECT * FROM notes WHERE NOT EXISTS (SELECT 1 FROM note_dates WHERE noteId = notes.id)")
    suspend fun missingDates(): List<Note>

    @Transaction suspend fun indexMissingDates() {
        missingDates().forEach { indexDates(it) }
    }
    suspend fun indexDates(note: Note) {
        // A marker prevents reprocessing undated notes on every search.
        saveDates(note.calendarDates().ifEmpty { listOf(NoteDate(note.id, 0, 0, 0, "")) })
    }
    @Transaction suspend fun update(note: Note) {
        updateRow(note)
        clearDates(note.id)
        indexDates(note)
    }
    @Transaction suspend fun insert(note: Note): Long {
        val id = insertRow(note)
        indexDates(note.copy(id = id))
        return id
    }
    @Query("SELECT * FROM notes ORDER BY createdAt DESC, id DESC") fun all(): Flow<List<Note>>
    @Query("SELECT * FROM notes") suspend fun list(): List<Note>
    @Query("SELECT * FROM notes WHERE id = :id") suspend fun byId(id: Long): Note?
}

@TypeConverters(DetailConverter::class, ActionConverter::class)
@Database(entities = [Note::class, SearchChunk::class, SearchTest::class, AssistantTask::class, NoteDate::class, ScheduledReminder::class], version = 7, exportSchema = false)
abstract class NotesDb : RoomDatabase() {
    abstract fun reminders(): ReminderDao
    abstract fun tasks(): AssistantTaskDao
    abstract fun notes(): NoteDao
    abstract fun search(): SearchDao
    companion object {
        @Volatile private var instance: NotesDb? = null
        fun open(context: Context): NotesDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, NotesDb::class.java, "notes.db")
                .addMigrations(object : Migration(1, 2) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE notes ADD COLUMN details TEXT NOT NULL DEFAULT '[]'")
                    }
                })
                .addMigrations(object : Migration(2, 3) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE notes ADD COLUMN reminders TEXT NOT NULL DEFAULT '[]'")
                    }
                })
                .addMigrations(object : Migration(3, 4) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE chunks (noteId INTEGER NOT NULL, position INTEGER NOT NULL, passage TEXT NOT NULL, vector BLOB NOT NULL, version TEXT NOT NULL, PRIMARY KEY(noteId, position))")
                        db.execSQL("CREATE TABLE search_tests (question TEXT NOT NULL, noteId INTEGER NOT NULL, id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
                    }
                })
                .addMigrations(object : Migration(4, 5) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE assistant_tasks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL COLLATE NOCASE, due TEXT, done INTEGER NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX index_assistant_tasks_title ON assistant_tasks(title)")
                    }
                })
                .addMigrations(object : Migration(5, 6) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("""CREATE TABLE note_dates (noteId INTEGER NOT NULL, month INTEGER NOT NULL,
                            day INTEGER NOT NULL, year INTEGER NOT NULL, label TEXT NOT NULL,
                            PRIMARY KEY(noteId, month, day, year, label),
                            FOREIGN KEY(noteId) REFERENCES notes(id) ON DELETE CASCADE)""")
                    }
                })
                .addMigrations(object : Migration(6, 7) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE scheduled_reminders (workId TEXT NOT NULL PRIMARY KEY, message TEXT NOT NULL, scheduledAt INTEGER NOT NULL)")
                    }
                })
                .build().also { instance = it }
        }
    }
}

private val labelSeparator = Regex("[^\\p{L}\\p{M}\\p{N}]+")
private fun labelWords(value: String) = value.lowercase().split(labelSeparator).filter { it.isNotBlank() }

internal fun Note.categoryLabel(): String? {
    val words = labelWords(kind)
    if (words.isEmpty() || words == listOf("other") || labelWords(title).containsAll(words)) return null
    return kind.replaceFirstChar { it.uppercase() }
}

internal data class Extracted(val note: Note, val unsure: List<String>)
internal fun validDate(value: String) = runCatching { LocalDate.parse(value).toString() }.getOrNull()
internal fun validAmount(value: String) = value.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

internal fun parsePhoto(json: String): Extracted? {
    val data = JSONObject(json)
    fun field(key: String) = (data.opt(key) as? String)?.trim()?.takeUnless { it.equals("null", true) }.orEmpty()
    fun items(key: String): List<String> {
        val array = data.getJSONArray(key)
        return List(array.length()) { array.getString(it).trim() }.filter { it.isNotEmpty() }
    }
    val text = field("text")
    if (!data.getBoolean("readable") || text.isBlank()) return null
    val unsure = items("unsure").toMutableList()
    val date = extractedNoteDate(field("date"), text)
    val amount = validAmount(data.opt("amount")?.toString().orEmpty())
    if (!data.isNull("date") && date == null) unsure.add("Date")
    if (!data.isNull("amount") && amount == null) unsure.add("Amount")
    val actions = suggestedActions(data.getJSONArray("todos"), sourceText = text)
    return Extracted(Note(kind = field("kind").replace(Regex("\\s+"), " ").takeIf { it.length <= 48 }.orEmpty(),
        title = field("title").ifBlank { "Untitled" }, text = text, date = date,
        details = parseDetails(data.optJSONArray("details")), amount = amount, reminders = actions, todos = actions.joinToString("\n") { it.title }), unsure.distinct())
}
