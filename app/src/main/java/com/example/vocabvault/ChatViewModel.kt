package com.example.vocabvault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

data class ChatUiState(
    val prompt: String = "",
    val reply: String? = null,
    val tokenCount: Int? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class ChatViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val generativeModel = Firebase.ai(
        backend = GenerativeBackend.googleAI()
    ).generativeModel("gemini-3.5-flash-lite")

    fun onPromptChanged(newPrompt: String) {
        _uiState.update { it.copy(prompt = newPrompt) }
    }

    fun sendPrompt() {
        val currentPrompt = _uiState.value.prompt.trim()
        if (currentPrompt.isEmpty()) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    reply = null,
                    tokenCount = null
                )
            }
            try {
                // Calculate token count before requesting generated response
                val tokenResponse = generativeModel.countTokens(currentPrompt)
                val totalTokens = tokenResponse.totalTokens

                // Generate response text from Gemini
                val response = generativeModel.generateContent(currentPrompt)
                val responseText = response.text.orEmpty()

                _uiState.update {
                    it.copy(
                        reply = responseText,
                        tokenCount = totalTokens,
                        isLoading = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.localizedMessage ?: "Failed to generate content."
                    )
                }
            }
        }
    }
}
