package com.example.vocabvault

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.CountTokensResponse
import com.google.firebase.ai.type.GenerativeBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

data class ChatUiState(
    val prompt: String = "",
    val reply: String? = null,
    val tokenCount: Int? = null,
    val isLoading: Boolean = false,
    val ttftMs: Long? = null,
    val totalTimeMs: Long? = null,
    val errorMessage: String? = null,
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val generativeModel = safeModel(
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel("gemini-3.5-flash-lite")
    )

    private var generateJob: Job? = null

    fun onPromptChanged(newPrompt: String) {
        _uiState.update { it.copy(prompt = newPrompt) }
    }

    fun sendPrompt() {
        val currentPrompt = _uiState.value.prompt.trim()
        if (currentPrompt.isEmpty() || _uiState.value.isLoading) return

        if (!isNetworkAvailable(getApplication())) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = AiError.NetworkOffline.message
                )
            }
            return
        }

        generateJob?.cancel()
        generateJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    reply = "",
                    tokenCount = null,
                    ttftMs = null,
                    totalTimeMs = null
                )
            }

            val mark = TimeSource.Monotonic.markNow()
            var measuredTtftMs: Long? = null

            try {
                // Step 1: Count tokens with retry
                val tokenResponse = withRetry<CountTokensResponse> {
                    generativeModel.countTokens(currentPrompt)
                }
                val totalTokens = tokenResponse.totalTokens

                _uiState.update { it.copy(tokenCount = totalTokens) }

                // Step 2: Stream content with stream retry policy (retries only before text arrives)
                var accumulatedReply = ""
                generativeModel.generateContentStreamWithRetry(currentPrompt, "AI chat") { chunk ->
                    if (measuredTtftMs == null) {
                        measuredTtftMs = mark.elapsedNow().inWholeMilliseconds
                    }
                    accumulatedReply += chunk.text.orEmpty()
                    val currentTotalMs = mark.elapsedNow().inWholeMilliseconds
                    _uiState.update { state ->
                        state.copy(
                            reply = accumulatedReply,
                            ttftMs = measuredTtftMs,
                            totalTimeMs = currentTotalMs
                        )
                    }
                }

                val finalTotalMs = mark.elapsedNow().inWholeMilliseconds
                _uiState.update { state ->
                    state.copy(
                        totalTimeMs = finalTotalMs
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val error = e.toAiError()
                _uiState.update { state ->
                    state.copy(
                        errorMessage = error.message
                    )
                }
            } finally {
                _uiState.update { state ->
                    state.copy(isLoading = false)
                }
            }
        }
    }

    fun retry() {
        sendPrompt()
    }

    fun cancelGeneration() {
        generateJob?.cancel()
        generateJob = null
        _uiState.update { it.copy(isLoading = false) }
    }
}
