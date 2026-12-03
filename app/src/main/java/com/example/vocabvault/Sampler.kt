package com.example.vocabvault

import kotlin.math.exp
import kotlin.random.Random

object Sampler {

    val scores: Map<String, Double> = mapOf(
        "flexible" to 4.0,
        "open" to 3.2,
        "customizable" to 2.8,
        "free" to 2.0,
        "everywhere" to 1.5,
        "fun" to 1.0
    )

    fun probabilities(
        scores: Map<String, Double>,
        temperature: Double
    ): Map<String, Double> {
        val temp = temperature.coerceAtLeast(0.01)
        val expScores = scores.mapValues { exp(it.value / temp) }
        val sumExp = expScores.values.sum()
        if (sumExp == 0.0) {
            val uniform = 1.0 / scores.size
            return scores.mapValues { uniform }
        }
        return expScores.mapValues { it.value / sumExp }
    }

    fun shortlist(
        wordsWithProbs: Map<String, Double>,
        topK: Int,
        topP: Double
    ): Map<String, Double> {
        if (wordsWithProbs.isEmpty()) return emptyMap()

        val sorted = wordsWithProbs.entries.sortedByDescending { it.value }
        val kFiltered = sorted.take(topK.coerceAtLeast(1))

        var cumulative = 0.0
        val pFiltered = mutableListOf<Map.Entry<String, Double>>()
        for (entry in kFiltered) {
            pFiltered.add(entry)
            cumulative += entry.value
            if (cumulative >= topP) break
        }

        val totalProb = pFiltered.sumOf { it.value }
        if (totalProb == 0.0) {
            val uniform = 1.0 / pFiltered.size
            return pFiltered.associate { it.key to uniform }
        }
        return pFiltered.associate { it.key to (it.value / totalProb) }
    }

    fun shortlist(
        scores: Map<String, Double>,
        temperature: Double,
        topK: Int,
        topP: Double
    ): Map<String, Double> {
        val probs = probabilities(scores, temperature)
        return shortlist(probs, topK, topP)
    }

    fun pick(words: Map<String, Double>, random: Random = Random): String {
        if (words.isEmpty()) return ""
        val total = words.values.sum()
        if (total == 0.0) return words.keys.first()

        val r = random.nextDouble() * total
        var cumulative = 0.0
        for ((word, prob) in words) {
            cumulative += prob
            if (r <= cumulative) {
                return word
            }
        }
        return words.keys.last()
    }
}
