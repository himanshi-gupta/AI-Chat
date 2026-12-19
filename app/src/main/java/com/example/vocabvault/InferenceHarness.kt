package com.example.vocabvault

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import java.util.Locale
import kotlin.math.roundToInt

internal enum class Where { DEVICE, CLOUD }

internal interface InferenceEngine {
    val name: String
    val where: Where
    suspend fun prepare()
    fun generate(prompt: String): Flow<String>
    suspend fun close()
}

internal data class HarnessTask(val name: String, val prompt: String, val enabled: Boolean = true)

internal val harnessTasks = listOf(
    HarnessTask("Short answer", "In one sentence, what does a ViewModel do in Android?"),
    HarnessTask("Summary", """Summarise this Android project update in three bullets:

        Our vocabulary app started with a cloud chat screen. Students liked asking for example sentences
        but often lost their connection on the train. We added an offline mode that lets a student
        download a language model at home and use it on the way to school. The model is optional
        because many students have older phones with little free storage. The first time they open
        offline chat, they can compare the size of several models before choosing one.

        A download can take several minutes. Students can leave the screen and check progress from
        a notification. By default the download waits for an unmetered connection. People who want
        to use mobile data can change this setting. If a connection drops, the app keeps the bytes
        already received. When the server supports range requests, the next attempt resumes from that
        position. Before showing a model in chat, the app checks the complete file against its expected
        checksum. An incomplete download never appears in the model picker.

        We also discovered that the smallest model was quick to open but struggled with some factual
        questions. A larger model answered more questions correctly on our small test set. It also
        needed more memory. To avoid keeping two models in memory, the app closes the current engine
        before switching to another one. Switching starts a fresh conversation.

        Next week the team will compare the time it takes to answer a short question, summarise
        a passage and extract structured data. Tests will run on both Wi-Fi and mobile data. We
        will record errors and heat alongside response times, then decide which tasks should stay
        on the phone. Private notes must stay offline regardless of which service is faster.""".trimIndent()),
    HarnessTask("JSON extraction", "Reply with only JSON with keys name, city, date: 'Priya flies to Pune on 14 March.'")
)

internal data class Sample(
    val task: String, val run: Int, val network: String, val firstMs: Long?, val totalMs: Long,
    val speed: Double?, val tokens: Int, val error: String?, val thermal: Int?, val answer: String = ""
)

internal data class EngineReport(
    val engine: String, val prepareMs: Long, val samples: List<Sample> = emptyList(),
    val failure: String? = null
)

internal class InferenceHarness(
    private val clock: () -> Long,
    private val network: () -> String,
    private val thermal: () -> Int?,
    private val timeoutMs: Long = 60_000
) {
    suspend fun measure(engine: InferenceEngine, task: HarnessTask, run: Int): Sample {
        val connection = network()
        var first: Long? = null
        var last: Long? = null
        var firstChars = 0
        val answer = StringBuilder()
        var chars = 0
        val start = clock()
        val error = try {
            val finished = withTimeoutOrNull(timeoutMs) {
                engine.generate(task.prompt).collect { piece ->
                    if (piece.isNotEmpty()) {
                        last = clock()
                        if (first == null) {
                            first = last
                            firstChars = piece.length
                        }
                        answer.append(piece)
                        chars += piece.length
                    }
                }
                true
            }
            when {
                finished == null -> "Timeout"
                first == null -> "Empty reply"
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.javaClass.simpleName
        }
        val end = if (error == null) checkNotNull(last) else clock()
        val decodeMs = end - (first ?: end)
        val speed = if (error == null && decodeMs > 0 && chars > firstChars)
            (chars - firstChars) * 250.0 / decodeMs else null
        return Sample(task.name, run, if (network() == connection) connection else "Changed",
            first?.minus(start), end - start, speed, chars / 4, error, thermal(), answer.toString())
    }

    suspend fun run(engines: List<InferenceEngine>, runs: Int,
                    progress: (String) -> Unit, publish: (EngineReport) -> Unit, tasks: List<HarnessTask> = harnessTasks) {
        for (engine in engines) {
            currentCoroutineContext().ensureActive()
            progress("Preparing ${engine.name}")
            val start = clock()
            try {
                try {
                    engine.prepare()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    publish(EngineReport(engine.name, clock() - start, failure = e.javaClass.simpleName))
                    continue
                }
                var report = EngineReport(engine.name, clock() - start)
                publish(report)
                for (task in tasks.filter { it.enabled }) {
                    for (i in 0..runs) {
                        currentCoroutineContext().ensureActive()
                        val step = if (i == 0) "Warm-up" else "Run $i of $runs"
                        progress("${engine.name} · ${task.name} · $step")
                        val sample = measure(engine, task, i)
                        if (i > 0) {
                            report = report.copy(samples = report.samples + sample)
                            publish(report)
                        }
                    }
                }
            } finally {
                withContext(NonCancellable) { engine.close() }
            }
        }
    }
}

internal fun <T : Comparable<T>> List<T>.percentile(p: Double): T? =
    if (isEmpty()) null else sorted()[((size - 1) * p).roundToInt()]

internal class TaskStats(val engine: String, samples: List<Sample>) {
    private val ok = samples.filter { it.error == null }
    val first = ok.mapNotNull { it.firstMs }.percentile(.5)
    val p90 = ok.mapNotNull { it.firstMs }.percentile(.9)
    val speed = ok.mapNotNull { it.speed }.percentile(.5)
    val total = ok.map { it.totalMs }.percentile(.5)
    val errors = "${samples.size - ok.size}/${samples.size}"
}

internal fun Double.rate() = String.format(Locale.US, "%.1f", this)

internal fun List<EngineReport>.toCsv() = buildString {
    appendLine("engine,prepare_ms,task,run,network,ttft_ms,total_ms,tokens_per_s,out_tokens,error,thermal")
    for (report in this@toCsv) {
        fun row(sample: Sample?) {
            val cells = listOf(report.engine, report.prepareMs, sample?.task, sample?.run, sample?.network,
                sample?.firstMs, sample?.totalMs, sample?.speed?.rate(), sample?.tokens,
                sample?.error ?: report.failure, sample?.thermal)
            appendLine(cells.joinToString(",") { value ->
                val raw = value?.toString().orEmpty()
                val safe = if (raw.firstOrNull() in listOf('=', '+', '-', '@')) "'$raw" else raw
                if (safe.any { it in ",\"\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
            })
        }
        if (report.failure != null) row(null)
        report.samples.forEach(::row)
    }
}

internal data class HarnessSession(
    val tasks: List<HarnessTask>,
    val id: Long = System.nanoTime(),
    val reports: Map<Int, EngineReport> = emptyMap(),
    val status: String = "Running"
)

internal data class HarnessState(
    val progress: String? = null,
    val sessions: List<HarnessSession> = emptyList()
)
