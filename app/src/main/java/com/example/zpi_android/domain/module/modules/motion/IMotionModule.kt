package com.example.zpi_android.domain.module.modules.motion

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule
import kotlin.math.sqrt

interface IMotionModule : IModule<ImuData, MotionState>{
    /**
     * Set current state of module as zero velocity state
     */
    fun zeroVelocityUpdate()

    /**
     * Set reference point
     */
    fun calibrate()
}

data class MotionState(
    /** Last available motion estimate for each routed device; absent before its first sample. */
    val devices: Map<String, DeviceMotionState> = emptyMap(),
    val updatedDeviceIds: Set<String> = emptySet(),
)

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
