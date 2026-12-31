package com.example.vocabvault

import com.google.firebase.ai.type.GenerateContentResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import android.os.SystemClock

internal enum class AiOutcome { OK, EMPTY, BLOCKED, ERROR, OVER_BUDGET }
internal data class AiCall(val feature: String, val model: String, val ms: Long, val outcome: AiOutcome,
    val input: Int = 0, val output: Int = 0, val cached: Int = 0, val usd: Double = 0.0,
    val error: String? = null)

internal fun interface AiLog {
    fun start(feature: String): (AiCall) -> Unit
}

internal object RecentCalls : AiLog {
    private val data = MutableStateFlow<List<AiCall>>(emptyList())
    val state = data.asStateFlow()
    override fun start(feature: String): (AiCall) -> Unit = { call ->
        synchronized(this) { data.value = (listOf(call) + data.value).take(100) }
    }
}

internal suspend fun observed(feature: String, model: String = CLOUD_MODEL,
    log: AiLog = RecentCalls, call: suspend () -> GenerateContentResponse): GenerateContentResponse {
    val finish = log.start(feature)
    val start = SystemClock.elapsedRealtime()
    fun elapsed() = SystemClock.elapsedRealtime() - start
    try {
        AiCosts.check()
        val reply = call()
        val usage = reply.usageMetadata
        val cost = if (usage != null && model in prices) costOf(feature, model, usage.promptTokenCount,
            usage.cachedContentTokenCount ?: 0, (usage.candidatesTokenCount ?: 0) + (usage.thoughtsTokenCount ?: 0)) else null
        val outcome = when {
            reply.promptFeedback?.blockReason != null -> AiOutcome.BLOCKED
            reply.text.isNullOrBlank() && reply.functionCalls.isEmpty() -> AiOutcome.EMPTY
            else -> AiOutcome.OK
        }
        AiCosts.record(feature, model, reply, elapsed())
        finish(AiCall(feature, model, elapsed(), outcome, cost?.input ?: 0, cost?.output ?: 0,
            cost?.cached ?: 0, cost?.usd ?: 0.0))
        return reply
    } catch (e: CancellationException) { throw e }
    catch (e: OverBudget) {
        finish(AiCall(feature, model, elapsed(), AiOutcome.OVER_BUDGET, error = "budget"))
        throw e
    } catch (e: Exception) {
        finish(AiCall(feature, model, elapsed(), AiOutcome.ERROR, error = e.javaClass.simpleName))
        throw e
    }
}

internal data class Health(val calls: Int, val errorRate: Double, val p50: Long, val p90: Long, val usd: Double)
internal fun health(calls: List<AiCall>): Health {
    val times = calls.map { it.ms }.sorted()
    fun percentile(p: Double) = if (times.isEmpty()) 0L else times[((times.size - 1) * p).toInt()]
    return Health(calls.size, if (calls.isEmpty()) 0.0 else calls.count { it.outcome != AiOutcome.OK }.toDouble() / calls.size,
        percentile(.5), percentile(.9), calls.sumOf { it.usd })
}

internal enum class FeedbackReason { WRONG, TOO_LONG, NOT_IN_NOTES, OTHER }
internal data class Feedback(val feature: String, val helpful: Boolean, val reason: FeedbackReason?)
internal object AnswerFeedback {
    private val data = MutableStateFlow<List<Feedback>>(emptyList())
    val state = data.asStateFlow()
    @Synchronized fun send(feature: String, helpful: Boolean, reason: FeedbackReason?) {
        data.value = (listOf(Feedback(feature, helpful, reason)) + data.value).take(100)
    }
}
