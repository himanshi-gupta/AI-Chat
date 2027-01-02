package com.example.vocabvault

import androidx.room.TypeConverter
import org.json.JSONArray
import org.json.JSONObject
import java.time.*
import java.util.UUID

data class NoteAction(
    val title: String, val date: String? = null, val time: String? = null,
    val alarm: Long? = null, val done: Boolean = false, val id: String = UUID.randomUUID().toString()
)

internal fun Note.actions() = reminders.ifEmpty {
    todos.lines().filter { it.isNotBlank() }.mapIndexed { i, title -> NoteAction(title, id = "legacy-$id-$i") }
}

internal fun Note.withActions(items: List<NoteAction>) =
    copy(reminders = items, todos = items.joinToString("\n") { it.title })

internal fun suggestedActions(array: JSONArray, now: LocalDateTime = LocalDateTime.now(), sourceText: String = "") =
    (0 until array.length()).mapNotNull { i ->
        val obj = array.optJSONObject(i)
        val title = ((obj?.opt("title") ?: array.opt(i)) as? String)?.trim().orEmpty()
        if (title.isEmpty() || obj?.optBoolean("completed") == true) return@mapNotNull null
        val date = obj?.optString("date")?.let { extractedNoteDate(it, sourceText) }
        val time = obj?.optString("time")?.takeIf { it.matches(Regex("([01]\\d|2[0-3]):[0-5]\\d")) }
        if (date != null && LocalDate.parse(date).atTime(time?.let { LocalTime.parse(it) } ?: LocalTime.MAX) <= now)
            return@mapNotNull null
        NoteAction(title, date, time)
    }.distinctBy { Triple(it.title, it.date, it.time) }

class ActionConverter {
    @TypeConverter fun encode(actions: List<NoteAction>) = JSONArray().apply {
        actions.forEach { a ->
            put(JSONObject().put("title", a.title).put("id", a.id).put("done", a.done)
                .put("date", a.date).put("time", a.time).put("alarm", a.alarm))
        }
    }.toString()

    @TypeConverter fun decode(json: String): List<NoteAction> {
        val array = JSONArray(json)
        return List(array.length()) { i ->
            val a = array.getJSONObject(i)
            NoteAction(a.getString("title"), a.opt("date") as? String, a.opt("time") as? String,
                (a.opt("alarm") as? Number)?.toLong(), a.getBoolean("done"), a.getString("id"))
        }
    }
}
