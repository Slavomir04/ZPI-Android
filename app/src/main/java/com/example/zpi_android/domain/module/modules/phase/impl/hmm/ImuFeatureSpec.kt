package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class ImuPreprocessing(
    val emaHalflifeSeconds: Double,
    val accNormMode: AccNormMode,
    val ayDiffPerSecond: Boolean,
    val ayCenterWindow: Int,
    val ayStdWindow: Int,
) {
    fun validate() {
        require(emaHalflifeSeconds.isFinite() && emaHalflifeSeconds > 0) { "Invalid IMU smoothing half-life" }
        require(ayCenterWindow > 0 && ayStdWindow > 0) { "Invalid ay preprocessing window" }
    }
}

@Serializable
internal enum class AccNormMode {
    @SerialName("gravity_relative") GRAVITY_RELATIVE,
    @SerialName("calibrated") CALIBRATED,
}

@Serializable
internal data class ImuFeature(
    val channel: ImuChannel,
    val operation: FeatureOperation,
    val window: Int = 0,
) {
    fun validate() {
        require(if (operation == FeatureOperation.VALUE) window == 0 else window > 0) {
            "Invalid window for $operation on $channel"
        }
    }
}

@Serializable
internal enum class ImuChannel {
    @SerialName("ax") AX,
    @SerialName("ay") AY,
    @SerialName("az") AZ,
    @SerialName("gx") GX,
    @SerialName("gy") GY,
    @SerialName("gz") GZ,
    @SerialName("linear_acc") LINEAR_ACC,
    @SerialName("acc_norm") ACC_NORM,
    @SerialName("gyro_norm") GYRO_NORM,
    @SerialName("ay_centered") AY_CENTERED,
    @SerialName("ay_diff") AY_DIFF,
    @SerialName("ay_std") AY_STD,
}

@Serializable
internal enum class FeatureOperation {
    @SerialName("value") VALUE,
    @SerialName("mean") MEAN,
    @SerialName("std") STD,
    @SerialName("min") MIN,
    @SerialName("max") MAX,
    @SerialName("lag") LAG,
}
