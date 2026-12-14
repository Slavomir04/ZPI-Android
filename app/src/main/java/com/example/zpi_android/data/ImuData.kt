package com.example.zpi_android.data

import kotlinx.serialization.Serializable

/** One raw BMI270 sample. Timestamps are microseconds; acceleration and rotation are sensor counts. */
@Serializable
data class ImuData(
    val deviceId: String,
    val controllerTimestampUs: Long,
    val receptionTimestampUs: Long,
    val refreshHz: Int,
    val accelRangeRaw: Int,
    val gyroRangeRaw: Int,
    val accelX: Short,
    val accelY: Short,
    val accelZ: Short,
    val gyroX: Short,
    val gyroY: Short,
    val gyroZ: Short
)
