package com.example.vocabvault

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DeviceUiState(
    val deviceFacts: DeviceFacts? = null,
    val nanoStatus: NanoStatus? = null,
    val isCheckingNano: Boolean = true,
    val modelFits: List<Pair<LocalModel, Fit>> = emptyList(),
    val biggestFittingModel: LocalModel? = null
)

class DeviceViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(DeviceUiState())
    val uiState: StateFlow<DeviceUiState> = _uiState.asStateFlow()

    init {
        loadDeviceCapability()
    }

    private fun loadDeviceCapability() {
        viewModelScope.launch {
            val context = getApplication<Application>()

            val facts = withContext(Dispatchers.IO) {
                readDeviceFacts(context)
            }

            val modelFits = catalogue.map { model ->
                model to fitOf(model, facts)
            }

            val biggestFit = modelFits
                .filter { it.second == Fit.FITS }
                .maxByOrNull { it.first.fileSizeGb }
                ?.first

            _uiState.update {
                it.copy(
                    deviceFacts = facts,
                    modelFits = modelFits,
                    biggestFittingModel = biggestFit
                )
            }

            val status = checkNano(context)

            _uiState.update {
                it.copy(
                    nanoStatus = status,
                    isCheckingNano = false
                )
            }
        }
    }
}
