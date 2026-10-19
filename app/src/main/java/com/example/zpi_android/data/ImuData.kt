package com.example.zpi_android.data

import kotlinx.serialization.Serializable

@Serializable
data class Vector3(
    val x: Float,
    val y: Float,
    val z: Float,
)

@Serializable
data class ImuData(
    val deviceId: String,
    val deviceTimestampMicros: Long,
    val receivedTimestampMicros: Long,
    val packetCounter: Long,
    val accelerationMetersPerSecondSquared: Vector3,
    val angularVelocityRadiansPerSecond: Vector3,
)
