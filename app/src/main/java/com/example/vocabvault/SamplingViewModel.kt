package com.example.vocabvault

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class WordProbabilityState(
    val word: String,
    val probability: Double,
    val shortlistedProbability: Double,
    val isShortlisted: Boolean,
    val pickCount: Int = 0
)

data class SamplingUiState(
    val sentence: String = "The best thing about Android is that it's ___",
    val temperature: Float = 1.0f,
    val topK: Int = 6,
    val topP: Float = 1.0f,
    val wordStates: List<WordProbabilityState> = emptyList(),
    val pickCounts: Map<String, Int> = emptyMap(),
    val totalPicks: Int = 0
)

class SamplingViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(SamplingUiState())
    val uiState: StateFlow<SamplingUiState> = _uiState.asStateFlow()

    init {
        updateSampling()
    }

    fun onTemperatureChanged(newTemp: Float) {
        val clamped = newTemp.coerceIn(0.1f, 2.0f)
        _uiState.update { it.copy(temperature = clamped) }
        updateSampling()
    }

    fun onTopKChanged(newTopK: Int) {
        val clamped = newTopK.coerceIn(1, 6)
        _uiState.update { it.copy(topK = clamped) }
        updateSampling()
    }

    fun onTopPChanged(newTopP: Float) {
        val clamped = newTopP.coerceIn(0.1f, 1.0f)
        _uiState.update { it.copy(topP = clamped) }
        updateSampling()
    }

    fun pick20Words() {
        val currentState = _uiState.value
        val rawProbs = Sampler.probabilities(Sampler.scores, currentState.temperature.toDouble())
        val shortlistedProbs = Sampler.shortlist(rawProbs, currentState.topK, currentState.topP.toDouble())

        if (shortlistedProbs.isEmpty()) return

        val counts = mutableMapOf<String, Int>()
        repeat(20) {
            val picked = Sampler.pick(shortlistedProbs)
            counts[picked] = (counts[picked] ?: 0) + 1
        }

        _uiState.update { state ->
            val updatedWordStates = state.wordStates.map { item ->
                item.copy(pickCount = counts[item.word] ?: 0)
            }
            state.copy(
                wordStates = updatedWordStates,
                pickCounts = counts,
                totalPicks = state.totalPicks + 20
            )
        }
    }

    private fun updateSampling() {
        _uiState.update { state ->
            val rawProbs = Sampler.probabilities(Sampler.scores, state.temperature.toDouble())
            val shortlistedProbs = Sampler.shortlist(rawProbs, state.topK, state.topP.toDouble())

            val wordStates = Sampler.scores.keys.map { word ->
                val rawProb = rawProbs[word] ?: 0.0
                val shortlistedProb = shortlistedProbs[word]
                val isShortlisted = shortlistedProb != null
                val count = state.pickCounts[word] ?: 0

                WordProbabilityState(
                    word = word,
                    probability = rawProb,
                    shortlistedProbability = shortlistedProb ?: 0.0,
                    isShortlisted = isShortlisted,
                    pickCount = count
                )
            }.sortedByDescending { it.probability }

            state.copy(wordStates = wordStates)
        }
    }
}
