package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import com.example.zpi_android.data.ImuData
import java.util.ArrayDeque
import kotlin.math.pow
import kotlin.math.sqrt

internal class ImuPhasePreprocessor(
    private val config: ImuPreprocessing,
    offsets: DoubleArray,
) {
    private val offsets = offsets.copyOf()
    private val gravityNorm = norm(offsets.take(3).toDoubleArray())
    private val ayHistorySize = maxOf(config.ayCenterWindow, config.ayStdWindow)
    private var timestampUs: Long? = null
    private var previousValues: DoubleArray? = null
    private val recentAy = ArrayDeque<Double>()

    fun update(sample: DoubleArray, unwrappedTimestampUs: Long): DoubleArray {
        require(sample.size == offsets.size)
        val dt = timestampUs?.let { (unwrappedTimestampUs - it) / 1_000_000.0 } ?: 0.0
        require(timestampUs == null || dt > 0.0)
        val previous = previousValues
        val values = DoubleArray(8)
        for (index in sample.indices) values[index] = sample[index] - offsets[index]
        values[6] = when (config.accNormMode) {
            AccNormMode.GRAVITY_RELATIVE -> norm(sample.copyOfRange(0, 3)) - gravityNorm
            AccNormMode.CALIBRATED -> norm(values.copyOfRange(0, 3))
        }
        values[7] = norm(values.copyOfRange(3, 6))
        if (previous != null) {
            val weight = 1.0 - 2.0.pow(-dt / config.emaHalflifeSeconds)
            for (index in values.indices) values[index] = previous[index] + weight * (values[index] - previous[index])
        }
        previousValues = values
        val acceleration = values.copyOfRange(0, 3)
        val ay = acceleration[1]
        recentAy.addLast(ay)
        if (recentAy.size > ayHistorySize) recentAy.removeFirst()
        val ayHistory = recentAy.toList()
        val motionAy = ayHistory.takeLast(config.ayStdWindow)
        val meanAy = motionAy.average()
        val stdAy = sqrt(motionAy.sumOf { (it - meanAy) * (it - meanAy) } / motionAy.size)
        val ayDifference = if (previous == null) 0.0 else (ay - previous[1]) / (if (config.ayDiffPerSecond) dt else 1.0)
        timestampUs = unwrappedTimestampUs
        return DoubleArray(ImuChannel.entries.size).also { channels ->
            values.copyInto(channels, endIndex = sample.size)
            channels[ImuChannel.LINEAR_ACC.ordinal] = norm(acceleration)
            channels[ImuChannel.ACC_NORM.ordinal] = values[6]
            channels[ImuChannel.GYRO_NORM.ordinal] = values[7]
            channels[ImuChannel.AY_CENTERED.ordinal] = ay - ayHistory.takeLast(config.ayCenterWindow).average()
            channels[ImuChannel.AY_DIFF.ordinal] = ayDifference
            channels[ImuChannel.AY_STD.ordinal] = stdAy
        }
    }

    private fun norm(values: DoubleArray): Double = sqrt(values.sumOf { it * it })

}

internal class ImuPhaseFeatures(private val features: List<ImuFeature>) {
    private val history = kotlin.collections.ArrayDeque<DoubleArray>()
    private val maxHistory = features.maxOf {
        it.window.toLong() + if (it.operation == FeatureOperation.LAG) 1L else 0L
    }.coerceAtLeast(1L)

    fun push(sample: DoubleArray): DoubleArray {
        require(sample.size == ImuChannel.entries.size && sample.all { it.isFinite() })
        history.addLast(sample.copyOf())
        if (history.size > maxHistory) history.removeFirst()
        return DoubleArray(features.size) { evaluate(features[it]) }
    }

    private fun evaluate(feature: ImuFeature): Double {
        val channel = feature.channel.ordinal
        val start = maxOf(0, history.size - feature.window)
        val indices = start until history.size
        val count = history.size - start
        return when (feature.operation) {
            FeatureOperation.VALUE -> history.last()[channel]
            FeatureOperation.LAG -> history.getOrNull(history.lastIndex - feature.window)?.get(channel) ?: 0.0
            FeatureOperation.MEAN -> indices.sumOf { history[it][channel] } / count
            FeatureOperation.STD -> {
                val mean = indices.sumOf { history[it][channel] } / count
                val squaredDeviation = indices.sumOf {
                    val difference = history[it][channel] - mean
                    difference * difference
                }
                sqrt(squaredDeviation / count)
            }
            FeatureOperation.MIN -> indices.minOf { history[it][channel] }
            FeatureOperation.MAX -> indices.maxOf { history[it][channel] }
        }
    }
}

internal fun ImuData.sensorValues(): DoubleArray = doubleArrayOf(
    accelX.toDouble(), accelY.toDouble(), accelZ.toDouble(),
    gyroX.toDouble(), gyroY.toDouble(), gyroZ.toDouble(),
)
