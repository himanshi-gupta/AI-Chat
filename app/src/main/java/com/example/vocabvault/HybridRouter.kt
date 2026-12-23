package com.example.vocabvault

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal enum class Kind(val title: String) { SHORT("Short"), SUMMARY("Summary"), JSON("JSON") }
internal enum class CloudPolicy(val title: String) { NEVER("Never"), WIFI_ONLY("Wi-Fi only"), ALLOWED("Allowed") }
internal data class AiRequest(val kind: Kind, val prompt: String, val privateText: Boolean = false)
internal data class Conditions(val deviceReady: Boolean, val online: Boolean, val wifi: Boolean,
    val metered: Boolean, val powerSave: Boolean, val thermal: Int, val policy: CloudPolicy)
internal data class RoutingRules(val maxTokens: Int = 900,
    val deviceWins: Set<Kind> = setOf(Kind.SHORT, Kind.JSON))
internal data class HybridRoute(val primary: Where?, val reason: String, val backup: Where? = null)
internal data class Decision(val kind: Kind, val route: String, val reason: String,
    val fallback: Boolean, val ms: Long, val outcome: String)

internal fun route(req: AiRequest, c: Conditions, rules: RoutingRules = RoutingRules()): HybridRoute {
    val cloudBlock = when {
        req.privateText -> "private request"
        c.policy == CloudPolicy.NEVER -> "cloud disabled"
        !c.online -> "offline"
        c.policy == CloudPolicy.WIFI_ONLY && (!c.wifi || c.metered) -> "requires unmetered Wi-Fi"
        else -> null
    }
    val deviceBlock = when {
        !c.deviceReady -> "no local model"
        req.prompt.length > rules.maxTokens * 4 -> "input too long for the phone"
        else -> null
    }
    return when {
        cloudBlock != null && deviceBlock != null -> HybridRoute(null, "$deviceBlock · $cloudBlock")
        cloudBlock != null -> HybridRoute(Where.DEVICE, cloudBlock)
        deviceBlock != null -> HybridRoute(Where.CLOUD, deviceBlock)
        c.thermal >= 3 -> HybridRoute(Where.CLOUD, "phone is hot", Where.DEVICE)
        c.powerSave -> HybridRoute(Where.CLOUD, "battery saver", Where.DEVICE)
        req.kind in rules.deviceWins -> HybridRoute(Where.DEVICE, "preferred for ${req.kind.title}", Where.CLOUD)
        else -> HybridRoute(Where.CLOUD, "preferred for summaries", Where.DEVICE)
    }
}

internal sealed interface RouteEvent {
    data class Source(val label: String) : RouteEvent
    data class Piece(val text: String) : RouteEvent
    data object Reset : RouteEvent
    data class Blocked(val reason: String) : RouteEvent
}

private val Where.label get() = if (this == Where.DEVICE) "On this phone" else "Cloud"

internal fun answer(req: AiRequest, conditions: () -> Conditions, rules: RoutingRules,
                    generate: (Where) -> Flow<String>, clock: () -> Long,
                    log: (Decision) -> Unit): Flow<RouteEvent> = flow {
    val start = clock()
    val plan = route(req, conditions(), rules)
    var source = plan.primary
    var fallback = false
    var outcome = "Cancelled"
    try {
        if (source == null) {
            outcome = "Blocked"
            emit(RouteEvent.Blocked(plan.reason))
            return@flow
        }
        for (engine in listOfNotNull(plan.primary, plan.backup)) {
            currentCoroutineContext().ensureActive()
            val now = route(req, conditions(), rules)
            if (engine != now.primary && engine != now.backup) continue
            source = engine
            fallback = engine != plan.primary
            val why = if (fallback) "${plan.primary?.label} failed" else plan.reason
            emit(RouteEvent.Source("${engine.label} · $why"))
            var received = false
            // Catch upstream failures only. Downstream cancellation must never initiate a retry.
            var failed = false
            channelFlow {
                try {
                    val complete = withTimeoutOrNull(60_000) {
                        generate(engine).collect { piece ->
                            if (piece.isNotEmpty()) {
                                received = true
                                send(piece)
                            }
                        }
                        true
                    }
                    if (complete == null || !received) failed = true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                } catch (_: OutOfMemoryError) {
                    failed = true
                }
            }.collect { emit(RouteEvent.Piece(it)) }
            if (!failed) {
                outcome = "Complete"
                return@flow
            }
            emit(RouteEvent.Reset)
        }
        outcome = "Failed"
        emit(RouteEvent.Blocked("No answer available. Check your connection or local model and retry."))
    } finally {
        log(Decision(req.kind, source?.label ?: "Blocked", plan.reason, fallback, clock() - start, outcome))
    }
}
