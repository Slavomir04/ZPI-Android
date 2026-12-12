package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import java.util.ArrayDeque
import kotlin.math.pow

internal class FixedLagHmmDecoder(private val config: HmmModelConfig) {
    private val initial = config.initial.toDoubleArray()
    private val parent = IntArray(initial.size) { it / config.statesPerPhase }
    private val rowOffsets = config.sparseTransition.rowOffsets.toIntArray()
    private val targets = config.sparseTransition.targets.toIntArray()
    private val transitionProbabilities = config.sparseTransition.probabilities.toDoubleArray()
    private val alphas = ArrayDeque<DoubleArray>()
    private val emissions = ArrayDeque<DoubleArray>()
    private var count = 0

    fun push(probabilities: DoubleArray): Int? {
        require(probabilities.size == HmmModelConfig.PHASE_COUNT && probabilities.all { it.isFinite() && it >= 0.0 })
        val emission = emissionOf(probabilities)
        val previous = alphas.peekLast()
        val predicted = if (previous == null) initial else DoubleArray(parent.size).also { result ->
            for (source in parent.indices) {
                for (edge in rowOffsets[source] until rowOffsets[source + 1]) {
                    result[targets[edge]] += previous[source] * transitionProbabilities[edge]
                }
            }
        }
        val alpha = DoubleArray(parent.size) { predicted[it] * emission[it] }.normalized()
        alphas.addLast(alpha)
        emissions.addLast(emission)
        if (alphas.size > config.lag + 1) {
            alphas.removeFirst()
            emissions.removeFirst()
        }
        count++
        return if (count > config.lag) label(0) else null
    }

    fun filtered(): Int = marginal(alphas.last(), DoubleArray(parent.size) { 1.0 })

    /**
     * Puts the latest step in [label], as if the classifier had been sure of it; earlier steps stay. When the decoder
     * already was in that phase, its duration states keep their weights, so the time already spent there still counts.
     */
    fun holdAt(label: Int) {
        if (alphas.isEmpty()) return
        val current = alphas.removeLast()
        val inPhase = parent.indices.filter { parent[it] == label }.sumOf { current[it] }
        val first = parent.indexOfFirst { it == label }
        alphas.addLast(DoubleArray(parent.size) {
            when {
                parent[it] != label -> 0.0
                inPhase > 0.0 -> current[it] / inPhase
                else -> if (it == first) 1.0 else 0.0
            }
        })
        emissions.removeLast()
        emissions.addLast(emissionOf(DoubleArray(HmmModelConfig.PHASE_COUNT) { if (it == label) 1.0 else 0.0 }))
    }

    fun flush(): List<Int> {
        val start = if (count <= config.lag) 0 else 1
        return (start until emissions.size).map { label(it) }
    }

    private fun emissionOf(probabilities: DoubleArray): DoubleArray {
        val scaled = DoubleArray(probabilities.size) { probabilities[it].coerceAtLeast(1e-3).pow(config.tau) }
        return DoubleArray(parent.size) { scaled[parent[it]] }
    }

    private fun label(index: Int): Int {
        val observations = emissions.toList()
        var beta = DoubleArray(parent.size) { 1.0 }
        for (step in observations.lastIndex downTo index + 1) {
            val next = DoubleArray(parent.size) { observations[step][it] * beta[it] }
            beta = DoubleArray(parent.size) { source ->
                var total = 0.0
                for (edge in rowOffsets[source] until rowOffsets[source + 1]) {
                    total += transitionProbabilities[edge] * next[targets[edge]]
                }
                total
            }.normalized()
        }
        return marginal(alphas.elementAt(index), beta)
    }

    private fun marginal(alpha: DoubleArray, beta: DoubleArray): Int {
        val scores = DoubleArray(HmmModelConfig.PHASE_COUNT)
        for (index in parent.indices) scores[parent[index]] += alpha[index] * beta[index]
        return scores.indices.maxBy { scores[it] }
    }

    private fun DoubleArray.normalized(): DoubleArray {
        val total = sum()
        check(total.isFinite() && total > 0.0) { "Invalid HMM probabilities" }
        for (index in indices) this[index] /= total
        return this
    }
}
