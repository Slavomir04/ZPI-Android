package com.example.zpi_android.domain.module.modules.tilt.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.tilt.ImuAxis
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorConfiguration
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorState
import kotlin.math.atan2
import kotlin.math.sqrt

internal class TiltSensor(configuration: TiltSensorConfiguration? = null) {
    private var lastAggregate: AggregatedImuData? = null

    var state = TiltSensorState(configuration = configuration)
        private set

    fun assign(configuration: TiltSensorConfiguration?) {
        if (state.configuration != configuration) {
            lastAggregate = null
            state = TiltSensorState(configuration = configuration)
        }
    }

    fun update(data: List<ImuData>) {
        val configuration = state.configuration
        val aggregate = configuration?.let { assigned ->
            data.filter { it.deviceId == assigned.deviceId }.aggregate()
        }
        if (configuration == null || aggregate == null || lastAggregate?.let { aggregate.isOlderThan(it) } == true) {
            state = state.copy(updatedInLastBatch = false)
            return
        }
        lastAggregate = aggregate
        state = state.copy(
            rawTiltDegrees = aggregate.inclination(configuration),
            updatedInLastBatch = true,
        )
    }

    fun calibrate(samples: List<ImuData>) {
        val deviceId = state.configuration?.deviceId
        require(samples.all { it.deviceId == deviceId }) {
            "Calibration samples must come from the assigned device"
        }
        calibrationOffset(samples)?.let(::setCalibrationOffset)
    }

    fun calibrationOffset(samples: List<ImuData>): Double? {
        val configuration = state.configuration ?: return null
        val aggregate = samples.filter { it.deviceId == configuration.deviceId }.aggregate()
        return aggregate?.inclination(configuration)
    }

    fun setCalibrationOffset(offset: Double) {
        state = state.copy(calibrationOffsetDegrees = offset)
    }

    fun clearCalibration() {
        state = state.copy(calibrationOffsetDegrees = null)
    }

    fun reset() {
        lastAggregate = null
        state = TiltSensorState(configuration = state.configuration)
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
