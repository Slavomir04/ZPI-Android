package com.example.zpi_android.data

data class Vector3(

    val x: Float,
    val y: Float,
    val z: Float,
)

data class ImuData(
    val deviceId: String,
    val deviceTimestampMicros: Long,
    val receivedTimestampMicros: Long,
    val packetCounter: Long,
    val accelerationMetersPerSecondSquared: Vector3,
    val angularVelocityRadiansPerSecond: Vector3,
)