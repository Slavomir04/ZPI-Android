package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
internal data class HmmModelConfig(
    val formatVersion: Int,
    val accelCutoffHz: Double,
    val gyroCutoffHz: Double,
    val inputName: String,
    val probabilitiesOutputName: String,
    val featureNames: List<String>,
    val baseChannels: List<String>,
    val windows: List<Int>,
    val statistics: List<String>,
    val lagChannels: List<String>,
    val lags: List<Int>,
    val classes: List<Int>,
    val prior: List<Double>,
    val transition: List<List<Double>>,
    val parent: List<Int>,
    val initial: List<Double>,
    val lag: Int,
    val tau: Double,
    val baselineHalflifeSeconds: Double,
    val motionWindow: Int,
    val accelRangeRaw: Int,
    val gyroRangeRaw: Int,
    val sensorUnits: String,
    val aggregationPeriodUs: Long,
) {
    fun validate() {
        require(formatVersion == 2 && sensorUnits == "bmi270_lsb" && aggregationPeriodUs == 0L)
        require(accelCutoffHz == 5.0 && gyroCutoffHz == 10.0)
        require(baseChannels == BASE_CHANNELS)
        require(windows.isNotEmpty() && windows.all { it > 0 })
        require(statistics == listOf("mean", "std", "min", "max"))
        require(lagChannels.all { it in baseChannels } && lags.all { it > 0 })
        val expectedFeatures = baseChannels + windows.flatMap { window ->
            statistics.flatMap { statistic -> baseChannels.map { "${it}_${statistic}$window" } }
        } + lags.flatMap { lag -> lagChannels.map { "${it}_lag$lag" } }
        require(featureNames == expectedFeatures) { "Unsupported feature order" }
        require(classes.isNotEmpty() && classes.distinct() == classes && classes.all { it in 0..3 })
        require(prior.size == 4 && prior.all { it.isFinite() && it > 0.0 })
        require(parent.isNotEmpty() && parent.all { it in 0..3 })
        require(initial.size == parent.size && initial.isDistribution())
        require(transition.size == parent.size && transition.all {
            it.size == parent.size && it.isDistribution()
        })
        require(lag >= 0 && tau.isFinite() && tau > 0.0)
        require(baselineHalflifeSeconds.isFinite() && baselineHalflifeSeconds > 0.0)
        require(motionWindow > 0 && accelRangeRaw in 0..3 && gyroRangeRaw in 0..4)
    }

    private fun List<Double>.isDistribution(): Boolean =
        all { it.isFinite() && it >= 0.0 } && abs(sum() - 1.0) < 1e-8

    companion object {
        val BASE_CHANNELS = listOf(
            "ax", "ay", "az", "gx", "gy", "gz",
            "linear_acc", "acc_norm", "gyro_norm", "ay_centered", "ay_diff", "ay_std",
        )
    }
}
