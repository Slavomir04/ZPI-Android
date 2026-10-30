package com.example.zpi_android.domain.module.modules.motion

import kotlin.math.sqrt

enum class MotionStatus { INITIALIZING, TRACKING, STATIONARY, UNRELIABLE, INTERRUPTED }

data class DeviceMotionState(
    val deviceId: String,

    val velX: Double = 0.0,
    val velY: Double = 0.0,
    val velZ: Double = 0.0,

    val accX: Double = 0.0,
    val accY: Double = 0.0,
    val accZ: Double = 0.0,

    val estimationStatus: MotionStatus = MotionStatus.INITIALIZING,
) {
    init {
        require(velX.isFinite() && velY.isFinite() && velZ.isFinite()) {
            "Velocity components must be finite"
        }
        require(accX.isFinite() && accY.isFinite() && accZ.isFinite()) {
            "Acceleration components must be finite"
        }
    }

    val speedMetersPerSecond: Double get() = sqrt(velX * velX + velY * velY + velZ * velZ)
}
