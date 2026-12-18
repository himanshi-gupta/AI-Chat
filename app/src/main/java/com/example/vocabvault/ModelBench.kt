package com.example.vocabvault

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

internal data class Probe(val question: String, val expected: String) {
    fun accepts(answer: String): Boolean {
        val text = answer.trim().lowercase(Locale.ROOT)
        return when (expected) {
            """{"ok":true}""" -> Regex("""\{\s*"ok"\s*:\s*true\s*\}""").matches(answer.trim())
            "workmanager" -> text.trimEnd('.').replace(" ", "") == expected
            else -> text.trimEnd('.', '!') == expected
        }
    }
}

internal val probes = listOf(
    Probe("What is the capital of Australia? One word.", "canberra"),
    Probe("What is 17 times 23? Only the number.", "391"),
    Probe("How many days are in a leap year? Only the number.", "366"),
    Probe("Translate 'thank you' into French. One word.", "merci"),
    Probe("Is Kotlin statically typed? Answer yes or no.", "yes"),
    Probe("""Reply with only this JSON: {"ok": true}""", """{"ok":true}"""),
    Probe("Which Android API schedules deferrable work across reboots? API name only.", "workmanager"),
    Probe("Spell Android backwards, letters only.", "diordna"),
    Probe("What is the plural of child? One word.", "children"),
    Probe("Translate the Hindi word पानी into English. One word.", "water")
)

internal data class ModelFile(val file: File, val bytes: Long)
internal data class BenchResult(
    val model: ModelFile, val backend: String, val loadMs: Long, val pssKb: Int,
    val answers: List<String>, val speed: Double?, val failures: List<String>, val fallbackReason: String? = null
) {
    val passed = answers.indices.count { probes[it].accepts(answers[it]) }
}

internal fun medianSpeed(values: List<Double?>): Double? =
    values.filterNotNull().sorted().takeIf { it.size == 3 }?.get(1)

private fun pssKb() = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss

internal enum class BenchBackend(val label: String, val attempts: List<String>) {
    AUTO("Auto", listOf("GPU", "CPU")), GPU("GPU", listOf("GPU")), CPU("CPU", listOf("CPU"))
}

internal data class BenchStep(
    val label: String,
    val backend: String,
    val question: String = "",
    val response: String = "",
    val started: Long = SystemClock.elapsedRealtime(),
    val timeoutSeconds: Int = 0,
    val failed: Int = 0
)

internal suspend fun <T : Any> timedRequest(seconds: Int, block: suspend () -> T): Result<T> =
    try {
        val value = withTimeoutOrNull(seconds * 1000L) { block() }
        if (value == null) Result.failure(IllegalStateException("Timed out after ${seconds}s"))
        else Result.success(value)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

internal suspend fun measureModel(
    context: Context, model: ModelFile, mode: BenchBackend, progress: (BenchStep) -> Unit
): BenchResult {
    return try {
        val result = runModel(context, model, mode, progress)
        if (mode == BenchBackend.AUTO && result.backend == "CPU") {
            result.copy(fallbackReason = "GPU initialization failed. Used CPU.")
        } else result
    } catch (e: FirstGpuRequestFailed) {
        // runModel closes the GPU engine before starting a fresh CPU measurement.
        runModel(context, model, BenchBackend.CPU) {
            progress(it.copy(label = "Retrying on CPU · ${it.label}"))
        }.copy(fallbackReason = e.message)
    }
}

private class FirstGpuRequestFailed(reason: String) : Exception(reason)

private suspend fun runModel(
    context: Context, model: ModelFile, mode: BenchBackend, progress: (BenchStep) -> Unit
): BenchResult {
    val llm = LocalLlm(context, benchmarkMode = true)
    val failures = mutableListOf<String>()
    val answers = mutableListOf<String>()
    suspend fun request(label: String, question: String, speedTest: Boolean): Double? {
        val seconds = if (speedTest) 180 else 30
        val step = BenchStep(label, llm.backend, question, timeoutSeconds = seconds, failed = failures.size)
        progress(step)
        val answer = StringBuilder()
        val result = timedRequest(seconds) {
            if (answers.isNotEmpty()) llm.reset()
            llm.sendMeasured(question, limit = if (speedTest) 256 else 32) {
                answer.append(it)
                progress(step.copy(response = answer.toString()))
            }
        }
        val error = result.exceptionOrNull()
        if (error != null) {
            val reason = error.message ?: "Generation failed"
            if (mode == BenchBackend.AUTO && llm.backend == "GPU" && answers.isEmpty()) {
                throw FirstGpuRequestFailed("GPU failed on question 1 ($reason). Retried on CPU.")
            }
            failures += "$label · $reason"
            if (!speedTest) answers += "Failed · $reason"
            return null
        }
        if (!speedTest) answers += answer.toString()
        return result.getOrThrow().tokensPerSecond
    }
    try {
        progress(BenchStep("Loading", mode.label))
        val before = pssKb()
        val load = llm.load(model.file, mode)
        val added = pssKb() - before
        probes.forEachIndexed { index, probe ->
            request("Question ${index + 1} of ${probes.size}", probe.question, false)
        }
        val speeds = List(3) { index ->
            request("Speed run ${index + 1} of 3",
                "Explain in about 120 words how an Android app should handle a slow network.", true)
        }
        return BenchResult(model, llm.backend, load, added, answers, medianSpeed(speeds), failures)
    } finally {
        withContext(NonCancellable) { llm.close() }
    }
}

internal data class BenchState(
    val step: BenchStep? = null,
    val started: Long = 0,
    val vitals: BenchVitals? = null,
    val files: List<ModelFile> = emptyList(),
    val selected: Set<ModelFile> = emptySet(),
    val results: List<BenchResult> = emptyList(),
    val errors: List<String> = emptyList(),
    val progress: String? = null
)
