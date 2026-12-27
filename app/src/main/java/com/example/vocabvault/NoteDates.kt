package com.example.vocabvault

import android.app.Application
import androidx.room.*
import java.time.*
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*

@Entity(tableName = "note_dates", primaryKeys = ["noteId", "month", "day", "year", "label"],
    foreignKeys = [ForeignKey(entity = Note::class, parentColumns = ["id"], childColumns = ["noteId"],
        onDelete = ForeignKey.CASCADE)])
data class NoteDate(val noteId: Long, val month: Int, val day: Int, val year: Int, val label: String)
// Zero marks an unspecified year or day. Never infer these from the scan timestamp.
private val months = Month.values().flatMap { m ->
    val name = m.name.lowercase(Locale.ROOT)
    listOf(name, name.take(3)).map { it to m.value }
}.toMap() + ("sept" to 9)
private val mon = months.keys.joinToString("|")
private val datePattern = Regex(
    """(?<![\p{L}\d])(?:(\d{4})-(\d{1,2})-(\d{1,2})|(\d{1,2})/(\d{1,2})(?:/(\d{4}))?|(\d{1,2})(?:st|nd|rd|th)?[ \t]+($mon)\.?(?:,?[ \t]+(\d{4}))?|($mon)\.?[ \t]+(?:(\d{4})|(\d{1,2})(?:st|nd|rd|th)?(?:,?[ \t]+(\d{4}))?))(?![\p{L}\d/])""",
    RegexOption.IGNORE_CASE
)

internal fun datesIn(text: String, id: Long = 0, label: String = "Mention"): List<NoteDate> =
    datePattern.findAll(text).mapNotNull { match ->
        val g = match.groupValues
        fun n(i: Int) = g[i].toIntOrNull() ?: 0
        val date = when {
            g[1].isNotEmpty() -> NoteDate(id, n(2), n(3), n(1), label)
            g[4].isNotEmpty() -> NoteDate(id, n(5), n(4), n(6), label)
            g[7].isNotEmpty() -> NoteDate(id, months.getValue(g[8].lowercase()), n(7), n(9), label)
            else -> NoteDate(id, months.getValue(g[10].lowercase()), n(12), n(11) + n(13), label)
        }
        if (date.day == 0 && g[11].isEmpty()) return@mapNotNull null
        date.takeIf { runCatching {
            LocalDate.of(if (it.year == 0) 2000 else it.year, it.month, it.day.coerceAtLeast(1))
        }.isSuccess }
    }.toList()

internal fun Note.calendarDates(): List<NoteDate> {
    val rows = buildList {
        addAll(datesIn(title, id, "Title"))
        addAll(datesIn(text, id))
        date?.let { addAll(datesIn(it, id, "Main date")) }
        details.forEach { addAll(datesIn(it.value, id, it.key)) }
        reminders.forEach { task -> task.date?.let { addAll(datesIn(it, id, "Task")) } }
    }
    return rows.distinct().filter { row ->
        row.year != 0 || rows.none { it.year != 0 && it.month == row.month && it.day == row.day }
    }
}

internal fun NoteDate.matches(query: NoteDate) =
    month == query.month && (query.day == 0 || day == query.day) &&
        (query.year == 0 || year == 0 || year == query.year)

internal fun NoteDate.displayDate() = listOfNotNull(day.takeIf { it > 0 },
    Month.of(month).name.take(3).lowercase().replaceFirstChar { it.uppercase() },
    year.takeIf { it > 0 } ?: "(year unspecified)").joinToString(" ")

internal suspend fun NotesDb.datedNotes(dates: List<NoteDate>): List<Pair<Note, NoteDate>> {
    val dao = notes()
    dao.indexMissingDates()
    return dao.dates(dates.map { it.month }.distinct()).filter { row -> dates.any(row::matches) }
        .sortedByDescending { it.year }.distinctBy { it.noteId }
        .mapNotNull { d -> dao.byId(d.noteId)?.let { it to d } }
}

internal suspend fun commitments(app: Application, call: GoalCall): Outcome {
    fun date(key: String) = runCatching {
        LocalDate.parse(call.args.getValue(key).jsonPrimitive.content)
    }.getOrElse { throw InvalidAction("Use a valid YYYY-MM-DD for $key.") }
    val start = date("startDate")
    val end = if ("endDate" in call.args) date("endDate") else start
    val days = end.toEpochDay() - start.toEpochDay()
    if (days !in 0L..30L) throw InvalidAction("Choose a range of 1 to 31 days.")
    val dates = (0L..days).map { start.plusDays(it) }
    val db = NotesDb.open(app)
    val matches = db.datedNotes(dates.map { NoteDate(0, it.monthValue, it.dayOfMonth, it.year, "") })
    val tasks = db.tasks().all().first().filter { !it.done && it.due in dates.map(LocalDate::toString) }
    val titles = matches.joinToString { it.first.title }
    return Outcome("Found " + matches.size + " notes · " + tasks.size + " open tasks · " + titles, buildJsonObject {
        put("startDate", start.toString())
        put("endDate", end.toString())
        putJsonArray("notes") {
            matches.take(10).forEach { (note, d) -> addJsonObject {
                put("title", note.title)
                put("matchedDate", d.displayDate())
                put("field", d.label)
                put("text", note.searchText().take(2000))
                putJsonArray("reminders") {
                    note.actions().filter { it.alarm != null && !it.done }.forEach {
                        addJsonObject {
                            put("title", it.title)
                            put("time", Instant.ofEpochMilli(requireNotNull(it.alarm)).atZone(ZoneId.systemDefault()).toString())
                        }
                    }
                }
            } }
        }
        put("limited", matches.size > 10 || matches.any { it.first.searchText().length > 2000 })
        putJsonArray("tasks") {
            tasks.forEach { task -> addJsonObject { put("title", task.title); put("due", task.due) } }
        }
    })
}
