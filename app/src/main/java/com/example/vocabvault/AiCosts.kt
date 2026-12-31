package com.example.vocabvault

import android.content.Context
import com.google.firebase.ai.type.GenerateContentResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.security.MessageDigest

internal data class Price(val input: Double, val cached: Double, val output: Double)
// Standard paid Gemini Developer API rates per million tokens.
internal val prices = mapOf(CLOUD_MODEL to Price(.30, .03, 2.50))
internal data class CallCost(val feature: String, val model: String, val input: Int, val cached: Int,
    val output: Int, val usd: Double, val durationMs: Long? = null)
internal fun costOf(feature: String, model: String, input: Int, cached: Int, output: Int): CallCost {
    val p = requireNotNull(prices[model]) { "Missing price for $model" }
    val c = cached.coerceIn(0, input.coerceAtLeast(0))
    return CallCost(feature, model, input.coerceAtLeast(0), c, output.coerceAtLeast(0),
        ((input.coerceAtLeast(0) - c) * p.input + c * p.cached + output.coerceAtLeast(0) * p.output) / 1_000_000)
}
internal class OverBudget : Exception("Today's AI budget is used. Try again tomorrow.")
internal data class CostState(val spent: Double = 0.0, val features: Map<String, Double> = emptyMap(),
    val calls: List<CallCost> = emptyList(), val hits: Int = 0, val input: Long = 0, val cached: Long = 0,
    val limit: Double = .02, val unreported: Int = 0)

internal object AiCosts {
    private lateinit var prefs: android.content.SharedPreferences
    private val data = MutableStateFlow(CostState())
    val state = data.asStateFlow()
    private var day = ""
    @Synchronized fun init(context: Context) {
        prefs = context.getSharedPreferences("ai-costs", Context.MODE_PRIVATE)
        refresh()
    }
    private fun refresh() {
        val now = LocalDate.now().toString()
        if (day == now) return
        day = now
        data.value = runCatching {
            val j = JSONObject(prefs.getString(now, "{}")!!)
            val f = j.optJSONObject("features") ?: JSONObject()
            val a = j.optJSONArray("calls") ?: JSONArray()
            CostState(j.optDouble("spent", 0.0), f.keys().asSequence().associateWith { f.getDouble(it) },
                (0 until a.length()).map { i -> a.getJSONObject(i).let {
                    CallCost(it.getString("feature"), it.getString("model"), it.getInt("input"),
                        it.getInt("cached"), it.getInt("output"), it.getDouble("usd"), if (it.isNull("ms")) null else it.getLong("ms"))
                } }, j.optInt("hits"), j.optLong("input"), j.optLong("cached"),
                prefs.getString("limit", ".02")!!.toDouble(), j.optInt("unreported"))
        }.getOrDefault(CostState())
    }
    private fun save() {
        val s = data.value
        val a = JSONArray()
        s.calls.forEach { a.put(JSONObject().put("feature", it.feature).put("model", it.model)
            .put("input", it.input).put("cached", it.cached).put("output", it.output).put("usd", it.usd).put("ms", it.durationMs ?: JSONObject.NULL)) }
        prefs.edit().putString(day, JSONObject().put("spent", s.spent).put("features", JSONObject(s.features))
            .put("calls", a).put("hits", s.hits).put("input", s.input).put("cached", s.cached)
            .put("unreported", s.unreported).toString()).putString("limit", s.limit.toString()).apply()
    }
    @Synchronized fun check() {
        refresh()
        if (data.value.spent >= data.value.limit) throw OverBudget()
    }
    @Synchronized fun record(feature: String, model: String, reply: GenerateContentResponse, durationMs: Long? = null) {
        refresh()
        val u = reply.usageMetadata
        val s = data.value
        if (u == null || model !in prices) {
            data.value = s.copy(unreported = s.unreported + 1)
        } else {
            val c = costOf(feature, model, u.promptTokenCount, u.cachedContentTokenCount ?: 0,
                (u.candidatesTokenCount ?: 0) + (u.thoughtsTokenCount ?: 0)).copy(durationMs = durationMs)
            data.value = s.copy(spent = s.spent + c.usd,
                features = s.features + (feature to ((s.features[feature] ?: 0.0) + c.usd)),
                calls = (listOf(c) + s.calls).take(20), input = s.input + c.input,
                cached = s.cached + c.cached)
        }
        save()
    }
    @Synchronized fun hit() { refresh(); data.value = data.value.copy(hits = data.value.hits + 1); save() }
    @Synchronized fun limit(value: Double) {
        if (!value.isFinite() || value <= 0) return
        refresh(); data.value = data.value.copy(limit = value); save()
    }
}

internal object ReplyCache {
    private data class Entry(val time: Long, val answer: NotesAnswer.Grounded)
    private val entries = LinkedHashMap<String, Entry>()
    fun key(question: String, sources: List<NoteSource>): String {
        val bytes = notesPrompt(question.trim(), sources).toByteArray()
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
    @Synchronized fun get(key: String): NotesAnswer.Grounded? {
        val entry = entries[key] ?: return null
        if (System.currentTimeMillis() - entry.time > 600_000) { entries.remove(key); return null }
        return entry.answer
    }
    @Synchronized fun put(key: String, answer: NotesAnswer.Grounded) {
        entries[key] = Entry(System.currentTimeMillis(), answer)
        if (entries.size > 50) entries.remove(entries.keys.first())
    }
}
