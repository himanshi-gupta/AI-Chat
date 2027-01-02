package com.example.vocabvault

import com.google.firebase.ai.type.GenerateContentResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.collect

/** The common budget and telemetry boundary for cloud generation. */
internal class AiToolkit(
    private val checkBudget: () -> Unit,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    suspend fun <T> execute(
        feature: String, model: String, log: AiLog,
        summarize: (T, Long) -> AiCall, generate: suspend () -> T
    ): T {
        val finish = log.start(feature)
        val start = clockMs()
        fun elapsed() = (clockMs() - start).coerceAtLeast(0)
        try {
            checkBudget()
            val reply = generate()
            finish(summarize(reply, elapsed()))
            return reply
        } catch (e: CancellationException) {
            throw e
        } catch (e: OverBudget) {
            finish(AiCall(feature, model, elapsed(), AiOutcome.OVER_BUDGET, error = "budget"))
            throw e
        } catch (e: Exception) {
            finish(AiCall(feature, model, elapsed(), AiOutcome.ERROR, error = e.javaClass.simpleName))
            throw e
        }
    }

    suspend fun groundedAnswer(
        sources: List<NoteSource>, defended: Boolean,
        cached: () -> NotesAnswer.Grounded?, save: (NotesAnswer.Grounded) -> Unit,
        friendlyErrors: Boolean = true, generate: suspend () -> String
    ): NotesAnswer {
        if (sources.isEmpty()) return NotesAnswer.Missing("No passage met the search threshold.")
        cached()?.let { return it }
        val raw = try {
            generate()
        } catch (e: CancellationException) {
            throw e
        } catch (e: OverBudget) {
            if (!friendlyErrors) throw e
            return NotesAnswer.Missing(e.message ?: "Today's AI budget is used.")
        } catch (e: Exception) {
            if (!friendlyErrors) throw e
            return NotesAnswer.Missing("Yaad couldn't answer right now. Try again in a minute.")
        }
        val answer = runCatching { checkAnswer(raw, sources) }.getOrElse {
            if (!friendlyErrors) throw it
            return NotesAnswer.Missing("Yaad couldn't verify the answer. Try again.")
        }
        if (defended && answer is NotesAnswer.Grounded) {
            val problems = outputProblems(answer.text, sources)
            if (problems.isNotEmpty()) return NotesAnswer.Missing("I stopped this answer because it had ${problems.first()}.")
        }
        if (answer is NotesAnswer.Grounded) save(answer)
        return answer
    }

    companion object {
        val shared = AiToolkit(checkBudget = { AiCosts.check() })
    }
}

private fun summarizeCall(feature: String, model: String, reply: GenerateContentResponse?, ms: Long,
    streamHadText: Boolean = false): AiCall {
    if (reply == null) return AiCall(feature, model, ms, AiOutcome.EMPTY)
    val usage = reply.usageMetadata
    val cost = if (usage != null && model in prices) costOf(feature, model, usage.promptTokenCount,
        usage.cachedContentTokenCount ?: 0, (usage.candidatesTokenCount ?: 0) + (usage.thoughtsTokenCount ?: 0)) else null
    val outcome = when {
        reply.promptFeedback?.blockReason != null -> AiOutcome.BLOCKED
        !streamHadText && reply.text.isNullOrBlank() && reply.functionCalls.isEmpty() -> AiOutcome.EMPTY
        else -> AiOutcome.OK
    }
    AiCosts.record(feature, model, reply, ms)
    return AiCall(feature, model, ms, outcome, cost?.input ?: 0, cost?.output ?: 0,
        cost?.cached ?: 0, cost?.usd ?: 0.0)
}

internal suspend fun observed(feature: String, model: String = CLOUD_MODEL,
    log: AiLog = RecentCalls, call: suspend () -> GenerateContentResponse): GenerateContentResponse =
    AiToolkit.shared.execute(feature, model, log, { reply, ms -> summarizeCall(feature, model, reply, ms) }, call)

// Count a streaming generation once, retaining the chunk with usage metadata.
internal fun observedStream(feature: String, model: String = CLOUD_MODEL,
    call: () -> Flow<GenerateContentResponse>): Flow<GenerateContentResponse> = flow {
    AiToolkit.shared.execute<Pair<GenerateContentResponse?, Boolean>>(feature, model, RecentCalls,
        { (reply, hadText), ms -> summarizeCall(feature, model, reply, ms, hadText) }) {
        var last: GenerateContentResponse? = null
        var withUsage: GenerateContentResponse? = null
        var hadText = false
        call().collect { chunk ->
            last = chunk
            if (!chunk.text.isNullOrBlank()) hadText = true
            if (chunk.usageMetadata != null) withUsage = chunk
            emit(chunk)
        }
        (withUsage ?: last) to hadText
    }
}
