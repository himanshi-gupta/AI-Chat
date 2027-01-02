package com.example.vocabvault

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.type.CountTokensResponse
import com.google.firebase.ai.type.FirebaseAIException
import com.google.firebase.ai.type.GenerateContentResponse
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException

sealed interface AiError {
    val message: String
    val isRetriable: Boolean

    data object NetworkOffline : AiError {
        override val message = "You are offline. Please check your internet connection."
        override val isRetriable = true
    }

    data object BudgetExceeded : AiError {
        override val message = "Today's AI budget is used. Try again tomorrow or adjust the daily limit."
        override val isRetriable = false
    }

    data object Timeout : AiError {
        override val message = "Request timed out after 30 seconds."
        override val isRetriable = true
    }

    data class RateLimited(
        override val message: String = "Rate limit or quota exceeded. Please try again shortly."
    ) : AiError {
        override val isRetriable = true
    }

    data class Unauthorized(
        override val message: String = "Authentication or App Check verification failed."
    ) : AiError {
        override val isRetriable = false
    }

    data class ServerError(
        override val message: String = "AI server error occurred. Please try again."
    ) : AiError {
        override val isRetriable = true
    }

    data class Unknown(
        override val message: String
    ) : AiError {
        override val isRetriable = true
    }
}

fun Throwable.toAiError(): AiError {
    val msg = localizedMessage ?: message ?: ""
    return when {
        this is OverBudget -> AiError.BudgetExceeded
        this is TimeoutCancellationException -> AiError.Timeout
        this is CancellationException -> throw this
        this is UnknownHostException || this is SocketTimeoutException || this is IOException -> AiError.NetworkOffline
        msg.contains("Too many attempts", ignoreCase = true) -> {
            AiError.RateLimited("App Check rate limit reached. Please wait a minute before retrying.")
        }
        this is FirebaseAIException -> {
            when {
                msg.contains("quota", ignoreCase = true) || msg.contains("rate", ignoreCase = true) || msg.contains("429") -> {
                    AiError.RateLimited()
                }
                msg.contains("API key", ignoreCase = true) || msg.contains("400") || msg.contains("403") || msg.contains("AppCheck", ignoreCase = true) -> {
                    AiError.Unauthorized()
                }
                msg.contains("500") || msg.contains("503") || msg.contains("server", ignoreCase = true) -> {
                    AiError.ServerError()
                }
                else -> AiError.Unknown(msg.ifBlank { "Firebase AI error occurred." })
            }
        }
        else -> AiError.Unknown(msg.ifBlank { "An unexpected error occurred." })
    }
}

fun isNetworkAvailable(context: Context): Boolean {
    val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val network = connectivityManager.activeNetwork ?: return false
    val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

suspend fun <T> withRetry(
    maxRetries: Int = 3,
    initialDelayMs: Long = 1000L,
    block: suspend () -> T
): T {
    var currentDelay = initialDelayMs
    repeat(maxRetries - 1) {
        try {
            return block()
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                // Timeouts are retriable
                delay(currentDelay)
                currentDelay *= 2
            } else {
                throw e
            }
        } catch (e: OverBudget) {
            throw e
        } catch (e: Throwable) {
            val aiError = e.toAiError()
            if (!aiError.isRetriable) {
                throw e
            }
            delay(currentDelay)
            currentDelay *= 2
        }
    }
    return block()
}

class SafeModel(
    val delegate: GenerativeModel,
    private val timeoutMs: Long = 30_000L
) {
    suspend fun countTokens(prompt: String): CountTokensResponse {
        return withTimeout(timeoutMs) {
            delegate.countTokens(prompt)
        }
    }

    suspend fun generateContent(prompt: String): GenerateContentResponse {
        return withTimeout(timeoutMs) {
            delegate.generateContent(prompt)
        }
    }

    fun generateContentStream(prompt: String): Flow<GenerateContentResponse> {
        return flow {
            withTimeout(timeoutMs) {
                delegate.generateContentStream(prompt).collect { chunk ->
                    emit(chunk)
                }
            }
        }
    }
}

fun safeModel(model: GenerativeModel, timeoutMs: Long = 30_000L): SafeModel {
    return SafeModel(model, timeoutMs)
}

suspend fun SafeModel.generateContentStreamWithRetry(
    prompt: String,
    feature: String,
    onChunk: suspend (GenerateContentResponse) -> Unit
) {
    var textArrived = false

    withRetry(maxRetries = 3) {
        if (textArrived) {
            return@withRetry
        }
        observedStream(feature) { generateContentStream(prompt) }.collect { chunk ->
            textArrived = true
            onChunk(chunk)
        }
    }
}
