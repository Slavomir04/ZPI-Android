package com.example.zpi_android.domain.module.modules.tilt

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule

enum class BarbellSide { LEFT, RIGHT }

interface IBarbelEndsTilt : IModule<ImuData, BarbellEndsTiltState> {
    /** ModuleService routes must include every device that can be assigned. Null removes a device. */
    fun assignDevice(side: BarbellSide, configuration: TiltSensorConfiguration?): BarbellEndsTiltState

    fun assignDevices(left: TiltSensorConfiguration?, right: TiltSensorConfiguration?): BarbellEndsTiltState

    /** Calibration and mounting configuration follow the device when sides are swapped. */
    fun swapDevices(): BarbellEndsTiltState

    fun calibrate(side: BarbellSide): Boolean

    /** Calibrates all assigned sensors atomically; fails if any assigned sensor has no valid tilt. */
    fun calibrate(): Boolean

    fun clearCalibration(side: BarbellSide): BarbellEndsTiltState

    fun clearCalibration(): BarbellEndsTiltState
}

data class BarbellEndsTiltState(
    val left: TiltSensorState = TiltSensorState(),
    val right: TiltSensorState = TiltSensorState(),
) {
    /** Right minus left, using the last available readings (not a synchronized measurement). */
    val differenceDegrees: Double? get() {
        val leftTilt = left.tiltDegrees ?: return null
        val rightTilt = right.tiltDegrees ?: return null
        return rightTilt - leftTilt
    }
}
