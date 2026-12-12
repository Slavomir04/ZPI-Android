package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
internal data class HmmModelConfig(
    val formatVersion: Int,
    val preprocessing: ImuPreprocessing,
    val features: List<ImuFeature>,
    val classes: List<Int>,
    val initial: List<Double>,
    val lag: Int,
    val tau: Double,
    val sparseTransition: SparseTransition,
) {
    val statesPerPhase: Int get() = initial.size / PHASE_COUNT

    fun validate() {
        require(formatVersion == FORMAT_VERSION) { "Unsupported phase detector format: $formatVersion" }
        preprocessing.validate()
        require(features.isNotEmpty()) { "Missing ONNX input features" }
        features.forEach { it.validate() }
        require(classes.size >= 2 && classes.distinct() == classes && classes.all { it in 0 until PHASE_COUNT }) {
            "Invalid phase classes"
        }
        require(initial.size % PHASE_COUNT == 0 && initial.isDistribution()) { "Invalid initial HSMM state distribution" }
        sparseTransition.validate(initial.size)
        require(lag >= 0 && tau.isFinite() && tau > 0.0)
    }

    private fun List<Double>.isDistribution(): Boolean =
        all { it.isFinite() && it >= 0.0 } && abs(sum() - 1.0) < 1e-8

    companion object {
        const val FORMAT_VERSION = 7
        const val PHASE_COUNT = 4
        const val ACCEL_RANGE_RAW = 1
        const val GYRO_RANGE_RAW = 1
        const val INPUT_NAME = "features"
        const val PROBABILITIES_OUTPUT_NAME = "probabilities"
    }
}

@Serializable
internal data class SparseTransition(
    val rowOffsets: List<Int>,
    val targets: List<Int>,
    val probabilities: List<Double>,
) {
    fun validate(states: Int) {
        require(rowOffsets.size == states + 1 && rowOffsets.first() == 0 && rowOffsets.last() == targets.size)
        require(targets.size == probabilities.size && targets.all { it in 0 until states })
        require(probabilities.all { it.isFinite() && it >= 0.0 })
        for (row in 0 until states) {
            val start = rowOffsets[row]
            val end = rowOffsets[row + 1]
            require(start >= 0 && end > start && end <= targets.size)
            require(abs((start until end).sumOf { probabilities[it] } - 1.0) < 1e-8)
        }
    }
}
