package com.example.vocabvault

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

enum class Source {
    ON_DEVICE,
    CLOUD
}

sealed interface Route {
    data object OnDevice : Route
    data class Cloud(val reason: String) : Route
    data class Blocked(val reason: String) : Route
}

sealed interface Event {
    data object Reset : Event
    data class SourceInfo(val source: Source, val reason: String? = null) : Event
    data class Piece(val text: String) : Event
}

fun chooseRoute(text: String, nanoReady: Boolean, cloudAllowed: Boolean): Route {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) {
        return Route.Blocked("Please enter some text to summarize.")
    }

    val tokenEstimate = trimmed.length / 4

    return when {
        tokenEstimate > 3500 -> {
            if (cloudAllowed) {
                Route.Cloud("Prompt too long for on-device context (> 3,500 tokens). Using cloud model.")
            } else {
                Route.Blocked("Prompt exceeds on-device context size (> 3,500 tokens) and cloud fallback is disabled.")
            }
        }
        nanoReady -> Route.OnDevice
        cloudAllowed -> Route.Cloud("Gemini Nano unavailable on this phone. Falling back to cloud model.")
        else -> Route.Blocked("Gemini Nano is unavailable on this device and cloud fallback is disabled.")
    }
}

fun summarizeWithFallback(
    text: String,
    nano: NanoSummarizer,
    cloudAllowed: Boolean
): Flow<Event> = flow {
    emit(Event.Reset)
    emit(Event.SourceInfo(Source.ON_DEVICE))
    nano.summarize(text).collect { piece ->
        emit(Event.Piece(piece))
    }
}
