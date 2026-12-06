package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import java.util.ArrayDeque
import kotlin.math.pow

internal class FixedLagHmmDecoder(private val config: HmmModelConfig) {
    private val transition = config.transition.map { it.toDoubleArray() }
    private val parent = config.parent.toIntArray()
    private val initial = config.initial.toDoubleArray()
    private val alphas = ArrayDeque<DoubleArray>()
    private val emissions = ArrayDeque<DoubleArray>()
    private var count = 0

    fun push(probabilities: DoubleArray): Int? {
        require(probabilities.size == 4 && probabilities.all { it.isFinite() && it >= 0.0 })
        val emission = emissionOf(probabilities)
        val previous = alphas.peekLast()
        val alpha = DoubleArray(parent.size) { target ->
            val prior = if (previous == null) initial[target] else
                parent.indices.sumOf { source -> previous[source] * transition[source][target] }
            prior * emission[target]
        }.normalized()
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

    /** Puts the latest step in the first state of [label], as if the classifier had been sure of it; earlier steps stay. */
    fun holdAt(label: Int) {
        if (alphas.isEmpty()) return
        val state = parent.indexOfFirst { it == label }
        alphas.removeLast()
        alphas.addLast(DoubleArray(parent.size) { if (it == state) 1.0 else 0.0 })
        emissions.removeLast()
        emissions.addLast(emissionOf(DoubleArray(4) { if (it == label) 1.0 else 0.0 }))
    }

    fun flush(): List<Int> {
        val start = if (count <= config.lag) 0 else 1
        return (start until emissions.size).map { label(it) }
    }

    private fun emissionOf(probabilities: DoubleArray): DoubleArray {
        val scaled = DoubleArray(4) { (probabilities[it].coerceIn(1e-3, 1.0) / config.prior[it]).pow(config.tau) }
        return DoubleArray(parent.size) { scaled[parent[it]] }
    }

    private fun label(index: Int): Int {
        val observations = emissions.toList()
        var beta = DoubleArray(parent.size) { 1.0 }
        for (step in observations.lastIndex downTo index + 1) {
            val next = DoubleArray(parent.size) { observations[step][it] * beta[it] }
            beta = DoubleArray(parent.size) { source ->
                parent.indices.sumOf { target -> transition[source][target] * next[target] }
            }.normalized()
        }
        return marginal(alphas.elementAt(index), beta)
    }

    private fun marginal(alpha: DoubleArray, beta: DoubleArray): Int {
        val scores = DoubleArray(4)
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
