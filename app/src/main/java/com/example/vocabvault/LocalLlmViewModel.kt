package com.example.vocabvault

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ChatMessage(
    val id: String,
    val sender: MessageSender,
    val text: String,
    val stats: ReplyStats? = null
)

sealed interface ModelLoadState {
    data object NotLoaded : ModelLoadState
    data object Loading : ModelLoadState
    data class Loaded(val loadTimeMs: Long, val backend: String) : ModelLoadState
    data class MissingFile(val expectedPath: String, val pushCommand: String) : ModelLoadState
}

data class OnDeviceChatUiState(
    val loadState: ModelLoadState = ModelLoadState.NotLoaded,
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val isStreaming: Boolean = false,
    val errorMessage: String? = null
)

class LocalLlmViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(OnDeviceChatUiState())
    val uiState: StateFlow<OnDeviceChatUiState> = _uiState.asStateFlow()

    private val localLlm = LocalLlm(application)
    private var streamJob: Job? = null
    private val modelFile = File(application.getExternalFilesDir(null), "gemma.litertlm")

    init {
        checkModelFile()
    }

    private fun checkModelFile() {
        val app = getApplication<Application>()
        val packageName = app.packageName
        val pushCmd = "adb push gemma.litertlm /sdcard/Android/data/$packageName/files/"

        if (!modelFile.isFile) {
            _uiState.update {
                it.copy(
                    loadState = ModelLoadState.MissingFile(
                        expectedPath = modelFile.absolutePath,
                        pushCommand = pushCmd
                    )
                )
            }
        }
    }

    fun loadModel() {
        if (_uiState.value.loadState is ModelLoadState.Loading || _uiState.value.loadState is ModelLoadState.Loaded) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(loadState = ModelLoadState.Loading, errorMessage = null)
            }

            try {
                val loadTime = withContext(Dispatchers.IO) {
                    localLlm.load(modelFile)
                }
                _uiState.update {
                    it.copy(
                        loadState = ModelLoadState.Loaded(
                            loadTimeMs = loadTime,
                            backend = localLlm.backend
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        loadState = ModelLoadState.NotLoaded,
                        errorMessage = e.message ?: "Failed to load local model."
                    )
                }
            }
        }
    }

    fun onInputTextChanged(text: String) {
        _uiState.update { it.copy(inputText = text) }
    }

    fun sendMessage() {
        val prompt = _uiState.value.inputText.trim()
        if (prompt.isEmpty() || _uiState.value.isStreaming) return

        if (_uiState.value.loadState !is ModelLoadState.Loaded) {
            _uiState.update { it.copy(errorMessage = "Please load the local model first.") }
            return
        }

        val userMsg = ChatMessage(
            id = System.currentTimeMillis().toString(),
            sender = MessageSender.USER,
            text = prompt
        )

        val modelMsgId = (System.currentTimeMillis() + 1).toString()
        val initialModelMsg = ChatMessage(
            id = modelMsgId,
            sender = MessageSender.INTERVIEWER,
            text = ""
        )

        _uiState.update { state ->
            state.copy(
                messages = state.messages + userMsg + initialModelMsg,
                inputText = "",
                isStreaming = true,
                errorMessage = null
            )
        }

        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            try {
                var streamedText = ""
                val stats = localLlm.sendMeasured(prompt) { piece ->
                    streamedText += piece
                    _uiState.update { state ->
                        val updatedMessages = state.messages.map { msg ->
                            if (msg.id == modelMsgId) {
                                msg.copy(text = streamedText)
                            } else {
                                msg
                            }
                        }
                        state.copy(messages = updatedMessages)
                    }
                }

                _uiState.update { state ->
                    val updatedMessages = state.messages.map { msg ->
                        if (msg.id == modelMsgId) {
                            msg.copy(text = streamedText, stats = stats)
                        } else {
                            msg
                        }
                    }
                    state.copy(messages = updatedMessages, isStreaming = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "Could not generate a reply.") }
            } finally {
                _uiState.update { state ->
                    state.copy(
                        messages = state.messages.filterNot { it.id == modelMsgId && it.text.isEmpty() },
                        isStreaming = false
                    )
                }
            }
        }
    }

    fun stopStreaming() {
        streamJob?.cancel()
    }

    fun newChat() {
        if (_uiState.value.isStreaming) return
        _uiState.update { it.copy(messages = emptyList(), inputText = "", errorMessage = null) }
        viewModelScope.launch { localLlm.reset() }
    }

    override fun onCleared() {
        super.onCleared()
        CoroutineScope(Dispatchers.IO).launch { localLlm.close() }
    }
}
