package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import com.example.zpi_android.data.ImuData
import java.util.ArrayDeque
import kotlin.math.expm1
import kotlin.math.ln
import kotlin.math.sqrt

internal class ImuPhasePreprocessor(
    private val config: HmmModelConfig,
    offsets: DoubleArray,
) {
    private val offsets = offsets.copyOf()
    private val gravityNorm = norm(offsets.take(3).toDoubleArray())
    private var timestampUs: Long? = null
    private var acceleration: DoubleArray? = null
    private var baseline: Double? = null
    private val recentAy = ArrayDeque<Double>()

    fun update(sample: ImuData, unwrappedTimestampUs: Long): DoubleArray {
        val values = sample.sensorValues()
        for (index in values.indices) values[index] -= offsets[index]
        val dt = timestampUs?.let { (unwrappedTimestampUs - it) / 1_000_000.0 } ?: 0.0
        require(timestampUs == null || dt > 0.0)
        val previousAy = acceleration?.get(1)
        val acceleration = values.copyOfRange(0, 3)
        this.acceleration = acceleration
        val ay = acceleration[1]
        val baselineAlpha = alpha(dt, config.baselineHalflifeSeconds)
        val baseline = baseline?.let { it + baselineAlpha * (ay - it) } ?: ay
        this.baseline = baseline
        val rawAcceleration = DoubleArray(3) { acceleration[it] + offsets[it] }
        val accNorm = norm(rawAcceleration) - gravityNorm
        val gyroNorm = norm(values.copyOfRange(3, 6))
        recentAy.addLast(ay)
        if (recentAy.size > config.motionWindow) recentAy.removeFirst()
        val meanAy = recentAy.sum() / recentAy.size
        val stdAy = sqrt(recentAy.sumOf { (it - meanAy) * (it - meanAy) } / recentAy.size)
        timestampUs = unwrappedTimestampUs
        return doubleArrayOf(
            acceleration[0], ay, acceleration[2], values[3], values[4], values[5],
            norm(acceleration), accNorm, gyroNorm, ay - baseline,
            if (previousAy == null) 0.0 else (ay - previousAy) / dt, stdAy,
        )
    }

    private fun alpha(dt: Double, halflife: Double): Double = -expm1(-ln(2.0) * dt / halflife)

    private fun norm(values: DoubleArray): Double = sqrt(values.sumOf { it * it })
}

internal class ImuPhaseFeatures(private val config: HmmModelConfig) {
    private val history = ArrayDeque<DoubleArray>()
    private val maxHistory = config.windows.max()
    private val lagIndices = config.lagChannels.map { config.baseChannels.indexOf(it) }

    fun push(sample: DoubleArray): DoubleArray {
        require(sample.size == config.baseChannels.size && sample.all { it.isFinite() })
        history.addLast(sample.copyOf())
        if (history.size > maxHistory) history.removeFirst()
        val rows = history.toList()
        val features = DoubleArray(config.featureNames.size)
        var position = 0
        for (value in sample) features[position++] = value
        for (windowSize in config.windows) {
            val start = maxOf(0, rows.size - windowSize)
            val count = rows.size - start
            val mean = DoubleArray(sample.size)
            val minimum = DoubleArray(sample.size) { Double.POSITIVE_INFINITY }
            val maximum = DoubleArray(sample.size) { Double.NEGATIVE_INFINITY }
            for (index in start until rows.size) {
                for (channel in sample.indices) {
                    val value = rows[index][channel]
                    mean[channel] += value
                    minimum[channel] = minOf(minimum[channel], value)
                    maximum[channel] = maxOf(maximum[channel], value)
                }
            }
            for (channel in mean.indices) mean[channel] /= count
            val std = DoubleArray(sample.size)
            for (index in start until rows.size) {
                for (channel in sample.indices) {
                    val difference = rows[index][channel] - mean[channel]
                    std[channel] += difference * difference
                }
            }
            for (channel in std.indices) std[channel] = sqrt(std[channel] / count)
            for (statistic in listOf(mean, std, minimum, maximum)) {
                for (value in statistic) features[position++] = value
            }
        }
        for (lag in config.lags) {
            val row = rows[maxOf(rows.size - 1 - lag, 0)]
            for (channel in lagIndices) features[position++] = row[channel]
        }
        return features
    }
}

internal fun ImuData.sensorValues(): DoubleArray = doubleArrayOf(
    accelX.toDouble(), accelY.toDouble(), accelZ.toDouble(),
    gyroX.toDouble(), gyroY.toDouble(), gyroZ.toDouble(),
)
