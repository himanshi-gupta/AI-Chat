package com.example.vocabvault

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface NanoReadyStatus {
    data class Downloading(val progressPercent: Int) : NanoReadyStatus
    data object Ready : NanoReadyStatus
    data object Unavailable : NanoReadyStatus
}

data class OfflineSummarizerUiState(
    val inputText: String = "",
    val cloudAllowed: Boolean = true,
    val nanoStatus: NanoReadyStatus = NanoReadyStatus.Downloading(0),
    val isNanoReady: Boolean = false,
    val isRunning: Boolean = false,
    val currentSource: Source? = null,
    val cloudReason: String? = null,
    val summaryText: String = "",
    val ttftMs: Long? = null,
    val totalTimeMs: Long? = null,
    val errorMessage: String? = null
)

class OfflineSummarizerViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(OfflineSummarizerUiState())
    val uiState: StateFlow<OfflineSummarizerUiState> = _uiState.asStateFlow()

    private val nano = NanoSummarizer(application)
    private var summarizeJob: Job? = null

    init {
        checkNanoReadiness()
    }

    private fun checkNanoReadiness() {
        viewModelScope.launch {
            val ready = nano.ensureReady { progress ->
                _uiState.update {
                    it.copy(nanoStatus = NanoReadyStatus.Downloading(progress))
                }
            }

            _uiState.update {
                it.copy(
                    isNanoReady = ready,
                    nanoStatus = if (ready) NanoReadyStatus.Ready else NanoReadyStatus.Unavailable
                )
            }
        }
    }

    fun onInputTextChanged(newText: String) {
        _uiState.update { it.copy(inputText = newText, errorMessage = null) }
    }

    fun onCloudAllowedChanged(allowed: Boolean) {
        _uiState.update { it.copy(cloudAllowed = allowed, errorMessage = null) }
    }

    fun summarize() {
        val currentText = _uiState.value.inputText
        val nanoReady = _uiState.value.isNanoReady
        val cloudAllowed = _uiState.value.cloudAllowed

        val route = chooseRoute(currentText, nanoReady, cloudAllowed)

        when (route) {
            is Route.Blocked -> {
                _uiState.update {
                    it.copy(errorMessage = route.reason)
                }
            }
            is Route.OnDevice -> {
                runSummarization(isCloud = false, reason = null)
            }
            is Route.Cloud -> {
                runSummarization(isCloud = true, reason = route.reason)
            }
        }
    }

    private fun runSummarization(isCloud: Boolean, reason: String?) {
        if (_uiState.value.isRunning) return

        summarizeJob?.cancel()
        summarizeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRunning = true,
                    errorMessage = null,
                    summaryText = "",
                    currentSource = if (isCloud) Source.CLOUD else Source.ON_DEVICE,
                    cloudReason = reason,
                    ttftMs = null,
                    totalTimeMs = null
                )
            }

            val startTime = SystemClock.elapsedRealtime()
            var firstWordMs: Long? = null

            try {
                if (!isCloud) {
                    summarizeWithFallback(
                        text = _uiState.value.inputText,
                        nano = nano,
                        cloudAllowed = _uiState.value.cloudAllowed
                    ).collect { event ->
                        when (event) {
                            Event.Reset -> {
                                _uiState.update { it.copy(summaryText = "") }
                            }
                            is Event.SourceInfo -> {
                                _uiState.update { it.copy(currentSource = event.source, cloudReason = event.reason) }
                            }
                            is Event.Piece -> {
                                if (firstWordMs == null && event.text.isNotBlank()) {
                                    firstWordMs = SystemClock.elapsedRealtime() - startTime
                                }
                                val currentTotal = SystemClock.elapsedRealtime() - startTime
                                _uiState.update { state ->
                                    state.copy(
                                        summaryText = state.summaryText + event.text,
                                        ttftMs = firstWordMs,
                                        totalTimeMs = currentTotal
                                    )
                                }
                            }
                        }
                    }
                } else {
                    _uiState.update { it.copy(summaryText = "") }
                    nano.summarizeInCloud(_uiState.value.inputText).collect { chunk ->
                        if (firstWordMs == null && chunk.isNotBlank()) {
                            firstWordMs = SystemClock.elapsedRealtime() - startTime
                        }
                        val currentTotal = SystemClock.elapsedRealtime() - startTime
                        _uiState.update { state ->
                            state.copy(
                                summaryText = state.summaryText + chunk,
                                ttftMs = firstWordMs,
                                totalTimeMs = currentTotal
                            )
                        }
                    }
                }

                val finalTotal = SystemClock.elapsedRealtime() - startTime
                _uiState.update { state ->
                    state.copy(totalTimeMs = finalTotal)
                }

            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val error = e.toAiError()
                _uiState.update { state ->
                    state.copy(errorMessage = error.message)
                }
            } finally {
                _uiState.update { state ->
                    state.copy(isRunning = false)
                }
            }
        }
    }

    fun cancelSummarization() {
        summarizeJob?.cancel()
        summarizeJob = null
        _uiState.update { it.copy(isRunning = false) }
    }

    override fun onCleared() {
        super.onCleared()
        nano.close()
    }
}
