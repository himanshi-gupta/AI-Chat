package com.example.vocabvault

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class SentencePair(val a: String, val b: String, val same: Boolean?)
internal data class ResultPair(val pair: SentencePair, val score: Float, val prefix: Boolean)
internal data class ScoreGap(val lowest: Float?, val highest: Float?) {
    val midpoint = if (lowest != null && highest != null && lowest > highest) (lowest + highest) / 2 else null
}
internal fun gap(rows: List<ResultPair>) = ScoreGap(
    rows.filter { it.pair.same == true }.minOfOrNull { it.score },
    rows.filter { it.pair.same == false }.maxOfOrNull { it.score }
)
private val samples = listOf(
    SentencePair("Dentist at 5 on Friday", "Doctor visit this week", true),
    SentencePair("Electricity bill due on the 18th", "Pay for the power before Friday", true),
    SentencePair("Buy milk and eggs", "Grocery list", true),
    SentencePair("Mummy ki dawai laani hai", "Buy Mom's medicine", true),
    SentencePair("Dentist at 5 on Friday", "Grocery list", false),
    SentencePair("Electricity bill due on the 18th", "Riya's wedding is on Friday", false),
    SentencePair("Buy milk and eggs", "Fix the login crash", false),
    SentencePair("Mummy ki dawai laani hai", "Electricity bill due on the 18th", false),
    SentencePair("Kal meri flight hai", "I'm flying tomorrow", true),
    SentencePair("Boarding pass", "Plane ticket", true),
    SentencePair("Recharge my phone", "Top up mobile balance", true),
    SentencePair("Collect dry cleaning", "Reserve a train seat", false),
    SentencePair("Wedding invitation", "Android Studio update", false)
)
internal data class LabState(
    val history: List<ResultPair> = emptyList(), val progress: String? = null,
    val error: String? = null, val limit: Float = 0.70f
)

internal class MeaningViewModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("meaning", 0)
    private val data = MutableStateFlow(LabState(limit = prefs.getFloat("limit", 0.70f)))
    val state = data.asStateFlow()

    fun applyLimit(value: Float) {
        prefs.edit().putFloat("limit", value).apply()
        data.value = data.value.copy(limit = value)
    }

    fun compare(prefix: Boolean, pairs: List<SentencePair> = samples) {
        if (data.value.progress != null) return
        viewModelScope.launch {
            try {
                val vectors = mutableMapOf<String, FloatArray>()
                suspend fun vector(text: String) = vectors.getOrPut(text) {
                    Embedder.forSimilarity(app, text, prefix)
                }
                pairs.forEachIndexed { i, pair ->
                    data.value = data.value.copy(progress = "Comparing ${i+1} of ${pairs.size}", error = null)
                    val score = cosine(vector(pair.a), vector(pair.b))
                    val previous = data.value.history
                    val old = previous.find { it.prefix == prefix && it.pair.a == pair.a && it.pair.b == pair.b }
                    val result = ResultPair(old?.pair ?: pair, score, prefix)
                    data.value = data.value.copy(history = listOf(result) + previous.filterNot { it == old })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                data.value = data.value.copy(error = e.message ?: "Unable to compare. Check the model file.")
            } finally {
                data.value = data.value.copy(progress = null)
            }
        }
    }
}

private fun Float?.display() = this?.let { String.format(Locale.US, "%.2f", it) } ?: "—"

@Composable
private fun MissingEmbedding(setup: (() -> Unit)? = null) {
    OutlinedCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Download EmbeddingGemma 2 in Model Setup (165 MB). It runs offline.")
            if (setup != null) Button(onClick = setup) { Text("Model Setup") }
        }
    }
}

@Composable
internal fun MeaningLab(setup: () -> Unit, vm: MeaningViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    var a by rememberSaveable { mutableStateOf("Pay the rent") }
    var b by rememberSaveable { mutableStateOf("Don't pay the rent") }
    var prefix by rememberSaveable { mutableStateOf(true) }
    var ready by remember { mutableStateOf(Embedder.file(context) != null) }
    val rows = state.history.filter { it.prefix == prefix }
    var limit by remember(state.limit) { mutableFloatStateOf(state.limit) }
    fun cardColor(score: Float, surface: Color): Color {
        val tint = if (score >= limit) Color(0x3822B467) else Color(0x38EF5350)
        return tint.compositeOver(surface)
    }
    val stats = gap(rows)
    val idle = state.progress == null
    Column(Modifier.fillMaxSize().imePadding()) {
        Surface(tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("🧭 Meaning Lab", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("EmbeddingGemma 2 · On device · CPU", style = MaterialTheme.typography.bodySmall)
            }
            if (!ready) item {
                MissingEmbedding(setup)
                TextButton(onClick = { ready = Embedder.file(context) != null }) { Text("Check again") }
            }
            item { OutlinedTextField(a, { a = it.take(1000) }, Modifier.fillMaxWidth(), label = { Text("First sentence") }) }
            item { OutlinedTextField(b, { b = it.take(1000) }, Modifier.fillMaxWidth(), label = { Text("Second sentence") }) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Use sentence similarity prefix", Modifier.weight(1f))
                    Switch(prefix, { prefix = it }, enabled = idle)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = ready && idle && a.isNotBlank() && b.isNotBlank(),
                        onClick = { vm.compare(prefix, listOf(SentencePair(a.trim(), b.trim(), null))) }) { Text("Compare") }
                    OutlinedButton(enabled = ready && idle, onClick = { vm.compare(prefix) }) { Text("Run ${samples.size} examples") }
                }
                state.progress?.let { Text(it); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            rows.firstOrNull()?.let { last ->
                item {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                        containerColor = cardColor(last.score, MaterialTheme.colorScheme.surface)
                    )) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Latest score  ${last.score.display()}", style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(progress = { last.score.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                            Text("Similar topics can score high even when the instructions are opposite.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item {
                    Text("Similarity threshold  ${limit.display()}", style = MaterialTheme.typography.titleMedium)
                    Slider(value = limit, onValueChange = { limit = kotlin.math.round(it * 100) / 100f },
                        onValueChangeFinished = { vm.applyLimit(limit) })
                    Text("Green at or above the threshold · Red below", style = MaterialTheme.typography.bodySmall)
                    Text("History · highest first", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium)
                }
                items(rows.sortedByDescending { it.score }) { row ->
                    OutlinedCard(colors = CardDefaults.outlinedCardColors(
                        containerColor = cardColor(row.score, MaterialTheme.colorScheme.surface)
                    )) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(row.pair.a, style = MaterialTheme.typography.bodyMedium)
                                Text(row.pair.b, style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(row.score.display(), style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item {
                    Text("Calibration · built-in examples only", style = MaterialTheme.typography.titleSmall)
                    Text("Lowest same  ${stats.lowest.display()}     Highest different  ${stats.highest.display()}")
                    when {
                        stats.lowest == null || stats.highest == null -> Text("Run the examples to find the midpoint.")
                        stats.midpoint == null -> Text("Scores overlap. No single threshold separates these examples.")
                        else -> Text("Midpoint ${stats.midpoint.display()}")
                    }
                }
            }
        }
    }
}

internal fun closestNotes(scores: List<Pair<Note, Float>>, id: Long, limit: Float) =
    scores.filter { it.first.id != id && it.second >= limit }.sortedByDescending { it.second }.take(3)

@Composable
internal fun SimilarNotes(note: Note, notes: List<Note>, open: (Long) -> Unit, vm: MeaningViewModel = viewModel()) {
    val context = LocalContext.current.applicationContext
    val state by vm.state.collectAsState()
    Text("Similar notes", style = MaterialTheme.typography.titleMedium)
    if (notes.size < 2) { Text("Save another note to compare."); return }
    if (Embedder.file(context) == null) { MissingEmbedding(); return }
    key(note.id, notes, state.limit) {
        var matches by remember { mutableStateOf<List<Pair<Note, Float>>?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            suspend fun vector(item: Note) = Embedder.forSimilarity(context, "${item.title}. ${item.text}".take(1000))
            try {
                val target = vector(note)
                val scores = notes.filter { it.id != note.id }.map { it to cosine(target, vector(it)) }
                matches = closestNotes(scores, note.id, state.limit)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
        }
        when {
            failed -> Text("Unable to compare notes. Check EmbeddingGemma in Model Setup.")
            matches == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            matches.isNullOrEmpty() -> Text("No matches at ${state.limit.display()}. Try calibrating in Meaning Lab.")
            else -> matches.orEmpty().forEach { (item, score) ->
                OutlinedCard(onClick = { open(item.id) }) {
                    Row(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(item.title, Modifier.weight(1f))
                        Text(score.display(), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}
