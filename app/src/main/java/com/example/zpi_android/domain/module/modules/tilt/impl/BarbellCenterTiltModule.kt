package com.example.zpi_android.domain.module.modules.tilt.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.tilt.BarbellCenterTiltState
import com.example.zpi_android.domain.module.modules.tilt.IBarbelLCenter
import com.example.zpi_android.domain.module.modules.tilt.ImuAxis
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorConfiguration
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorState
import kotlin.math.atan2
import kotlin.math.sqrt

class BarbellCenterTiltModule(
    configuration: TiltSensorConfiguration? = null,
) : IBarbelLCenter {
    private var state = TiltSensorState(configuration = configuration)
    private var lastAggregate: AggregatedImuData? = null

    override fun update(data: List<ImuData>): BarbellCenterTiltState {
        val configuration = state.configuration
        val aggregate = configuration?.let { assigned ->
            data.filter { it.deviceId == assigned.deviceId }.aggregate()
        }
        if (configuration == null || aggregate == null ||
            lastAggregate?.let { aggregate.isOlderThan(it) } == true
        ) {
            state = state.copy(updatedInLastBatch = false)
            return getState()
        }

        lastAggregate = aggregate
        state = state.copy(
            rawTiltDegrees = aggregate.inclination(configuration),
            updatedInLastBatch = true,
        )
        return getState()
    }

    override fun getState(): BarbellCenterTiltState = BarbellCenterTiltState(state)

    /** Clears readings and calibration while retaining the device assignment. */
    override fun reset(): BarbellCenterTiltState {
        lastAggregate = null
        state = TiltSensorState(configuration = state.configuration)
        return getState()
    }

    override fun assignDevice(configuration: TiltSensorConfiguration?): BarbellCenterTiltState {
        if (state.configuration != configuration) {
            lastAggregate = null
            state = TiltSensorState(configuration = configuration)
        }
        return getState()
    }

    override fun calibrate(samples: List<ImuData>) {
        val configuration = state.configuration
        require(samples.all { it.deviceId == configuration?.deviceId }) {
            "Calibration samples must come from the assigned device"
        }
        if (configuration == null) return

        val offset = samples.aggregate()?.inclination(configuration) ?: return
        state = state.copy(calibrationOffsetDegrees = offset)
    }

    fun clearCalibration(): BarbellCenterTiltState {
        state = state.copy(calibrationOffsetDegrees = null)
        return getState()
    }

    companion object {
        fun create(
            deviceId: String? = null,
            longitudinalAxis: ImuAxis = ImuAxis.X,
            invertDirection: Boolean = false,
        ): BarbellCenterTiltModule = BarbellCenterTiltModule(
            deviceId?.let { TiltSensorConfiguration(it, longitudinalAxis, invertDirection) },
        )
    }
}

/**
 * Gravity-based inclination: positive means the selected axis points upwards.
 * Linear acceleration during movement affects this estimate; no heading/yaw is inferred.
 */
private fun AggregatedImuData.inclination(configuration: TiltSensorConfiguration): Double? {
    val x = accelX
    val y = accelY
    val z = accelZ
    if (x == 0.0 && y == 0.0 && z == 0.0) return null

    val (along, perpendicularSquared) = when (configuration.longitudinalAxis) {
        ImuAxis.X -> x to (y * y + z * z)
        ImuAxis.Y -> y to (x * x + z * z)
        ImuAxis.Z -> z to (x * x + y * y)
    }
    val degrees = Math.toDegrees(atan2(along, sqrt(perpendicularSquared)))
    return if (configuration.invertDirection) -degrees else degrees
}
