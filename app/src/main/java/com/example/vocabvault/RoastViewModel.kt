package com.example.vocabvault

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

data class RoastResult(
    val roast: String,
    val fix: String,
    val score: Int
)

data class RoastUiState(
    val codeInput: String = "",
    val selectedStyle: Style = Style.EXAMPLES,
    val isRoasting: Boolean = false,
    val rawReply: String = "",
    val parsedRoast: RoastResult? = null,
    val errorMessage: String? = null
)

class RoastViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(RoastUiState())
    val uiState: StateFlow<RoastUiState> = _uiState.asStateFlow()

    private val safeModels: Map<Style, SafeModel> = Style.entries.associateWith { style ->
        safeModel(modelFor(style))
    }

    private var roastJob: Job? = null

    fun onCodeChanged(newCode: String) {
        _uiState.update { it.copy(codeInput = newCode) }
    }

    fun onStyleSelected(style: Style) {
        _uiState.update { it.copy(selectedStyle = style) }
    }

    fun roastCode() {
        val code = _uiState.value.codeInput.trim()
        if (code.isEmpty() || _uiState.value.isRoasting) return

        if (!isNetworkAvailable(getApplication())) {
            _uiState.update {
                it.copy(
                    isRoasting = false,
                    errorMessage = AiError.NetworkOffline.message
                )
            }
            return
        }

        roastJob?.cancel()
        roastJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRoasting = true,
                    errorMessage = null,
                    rawReply = "",
                    parsedRoast = null
                )
            }

            try {
                val currentStyle = _uiState.value.selectedStyle
                val model = safeModels[currentStyle] ?: safeModel(modelFor(currentStyle))

                val prompt = "Here is my Kotlin code to roast:\n\n```kotlin\n$code\n```"
                var accumulatedReply = ""

                model.generateContentStreamWithRetry(prompt, "Roast code") { chunk ->
                    accumulatedReply += chunk.text.orEmpty()
                    val parsed = parseRoastOutput(accumulatedReply)
                    _uiState.update { state ->
                        state.copy(
                            rawReply = accumulatedReply,
                            parsedRoast = parsed
                        )
                    }
                }

                _uiState.update { state ->
                    state.copy(
                        isRoasting = false,
                        parsedRoast = parseRoastOutput(state.rawReply)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val error = e.toAiError()
                _uiState.update {
                    it.copy(
                        isRoasting = false,
                        errorMessage = error.message
                    )
                }
            } finally {
                _uiState.update { it.copy(isRoasting = false) }
            }
        }
    }

    fun retry() {
        roastCode()
    }
}

fun parseRoastOutput(text: String): RoastResult? {
    if (text.isBlank()) return null
    var score: Int? = null

    val lines = text.lines()
    var currentSection: String? = null
    val roastLines = mutableListOf<String>()
    val fixLines = mutableListOf<String>()

    for (line in lines) {
        val trimmed = line.trim()
        when {
            trimmed.startsWith("Roast:", ignoreCase = true) -> {
                currentSection = "ROAST"
                val content = line.substringAfter(":").trim()
                if (content.isNotEmpty()) roastLines.add(content)
            }
            trimmed.startsWith("Fix:", ignoreCase = true) -> {
                currentSection = "FIX"
                val content = line.substringAfter(":").trim()
                if (content.isNotEmpty()) fixLines.add(content)
            }
            trimmed.startsWith("Score:", ignoreCase = true) -> {
                currentSection = "SCORE"
                val scoreStr = line.substringAfter(":").trim().filter { it.isDigit() }
                score = scoreStr.toIntOrNull()?.coerceIn(0, 10)
            }
            else -> {
                when (currentSection) {
                    "ROAST" -> roastLines.add(line)
                    "FIX" -> fixLines.add(line)
                }
            }
        }
    }

    val roastStr = roastLines.joinToString("\n").trim()
    val fixStr = fixLines.joinToString("\n").trim()
        .removeSurrounding("```kotlin", "```")
        .removeSurrounding("```", "```")
        .trim()

    return if (roastStr.isNotEmpty() && fixStr.isNotEmpty() && score != null) {
        RoastResult(roast = roastStr, fix = fixStr, score = score)
    } else {
        null
    }
}
