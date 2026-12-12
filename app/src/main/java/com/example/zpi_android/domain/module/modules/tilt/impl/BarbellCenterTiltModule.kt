package com.example.zpi_android.domain.module.modules.tilt.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.motion.impl.Vector3
import com.example.zpi_android.domain.module.modules.tilt.BarbellCenterTiltState
import com.example.zpi_android.domain.module.modules.tilt.IBarbelTiltCenter
import com.example.zpi_android.domain.module.modules.tilt.ImuAxis
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorConfiguration
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

class BarbellCenterTiltModule(
    configuration: TiltSensorConfiguration? = null,
) : IBarbelTiltCenter {
    private var state = TiltSensorState(configuration = configuration)
    private var lastSample: ImuData? = null
    private var lastTiltSample: ImuData? = null
    private var elevationDegrees: Double? = null
    private var gyroOffset = Vector3()

    override fun update(data: List<ImuData>): BarbellCenterTiltState {
        val configuration = state.configuration ?: return getState()
        val samples = data.filter { it.deviceId == configuration.deviceId }
        if (samples.isEmpty()) return getState()

        val referenceTimestampUs = (lastSample ?: samples.first()).controllerTimestampUs
        val timeOrder = compareBy<ImuData> { it.receptionTimestampUs }
            .thenBy { it.controllerDeltaUs(referenceTimestampUs) }
        val longitudinalAxis = when (configuration.longitudinalAxis) {
            ImuAxis.X -> Vector3(x = 1.0)
            ImuAxis.Y -> Vector3(y = 1.0)
            ImuAxis.Z -> Vector3(z = 1.0)
        }
        for (sample in samples.sortedWith(timeOrder)) {
            if (lastSample?.let { timeOrder.compare(sample, it) < 0 } == true) continue
            lastSample = sample
            addSample(sample, longitudinalAxis)
        }

        state = state.copy(
            rawTiltDegrees = elevationDegrees?.let { if (configuration.invertDirection) -it else it },
            lastUpdatedAtUs = lastTiltSample?.receptionTimestampUs,
        )
        return getState()
    }

    private fun addSample(sample: ImuData, longitudinalAxis: Vector3) {
        if (sample.accelRangeRaw !in 0..3 || sample.gyroRangeRaw !in 0..4) return
        val accelLsbPerG = ACCEL_LSB_PER_G_AT_2G / (1 shl sample.accelRangeRaw)
        val acceleration = Vector3(sample.accelX / accelLsbPerG, sample.accelY / accelLsbPerG, sample.accelZ / accelLsbPerG)
        val force = acceleration.length()
        if (force < MIN_FORCE_G) return

        val tiltAxis = longitudinalAxis.cross(acceleration)
        val horizontal = tiltAxis.length()
        val accelerometerElevation = Math.toDegrees(atan2(longitudinalAxis.dot(acceleration), horizontal))
        val stepUs = lastTiltSample?.let { sample.controllerDeltaUs(it.controllerTimestampUs) }
        if (stepUs == 0L) return
        lastTiltSample = sample
        val previousElevation = elevationDegrees
        if (previousElevation == null || stepUs == null || stepUs !in 0L..MAX_STEP_US) {
            elevationDegrees = accelerometerElevation
            return
        }
        val dt = stepUs / 1e6
        val gyroLsbPerDps = GYRO_LSB_PER_DPS_AT_2000 * (1 shl sample.gyroRangeRaw)
        val rotation = Vector3(sample.gyroX / gyroLsbPerDps, sample.gyroY / gyroLsbPerDps, sample.gyroZ / gyroLsbPerDps)
        val forceDeviation = abs(force - 1.0)
        if (forceDeviation < STILL_FORCE_G && rotation.length() < STILL_ROTATION_DPS) {
            val weight = minOf(1.0, dt / GYRO_OFFSET_TIME_CONSTANT_S)
            gyroOffset += (rotation - gyroOffset) * weight
        }

        var elevation = previousElevation
        if (horizontal > 0.0) {
            elevation += (rotation - gyroOffset).dot(tiltAxis) / horizontal * dt
        }
        if (forceDeviation < STEADY_FORCE_G) {
            elevation += dt / (ACCELEROMETER_TIME_CONSTANT_S + dt) * (accelerometerElevation - elevation)
        }
        elevationDegrees = elevation.coerceIn(-90.0, 90.0)
    }

    override fun getState(): BarbellCenterTiltState = BarbellCenterTiltState(state)

    /** Restores the initial state for the assigned device. */
    override fun reset(): BarbellCenterTiltState = reset(state.configuration)

    override fun resetReadings(): BarbellCenterTiltState {
        clearSampleHistory()
        state = state.copy(rawTiltDegrees = null, lastUpdatedAtUs = null)
        return getState()
    }

    override fun assignDevice(configuration: TiltSensorConfiguration?): BarbellCenterTiltState =
        if (state.configuration != configuration) reset(configuration) else getState()

    private fun reset(configuration: TiltSensorConfiguration?): BarbellCenterTiltState {
        clearSampleHistory()
        gyroOffset = Vector3()
        state = TiltSensorState(configuration = configuration)
        return getState()
    }

    private fun clearSampleHistory() {
        lastSample = null
        lastTiltSample = null
        elevationDegrees = null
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
        private const val ACCELEROMETER_TIME_CONSTANT_S = 0.5
        private const val STEADY_FORCE_G = 0.1
        private const val STILL_FORCE_G = 0.03
        private const val STILL_ROTATION_DPS = 3.0
        private const val GYRO_OFFSET_TIME_CONSTANT_S = 2.0
        private const val MAX_STEP_US = 100_000L
        private const val MIN_FORCE_G = 0.2
        private const val ACCEL_LSB_PER_G_AT_2G = 16_384.0
        private const val GYRO_LSB_PER_DPS_AT_2000 = 16.384

        fun create(
            deviceId: String? = null,
            longitudinalAxis: ImuAxis = ImuAxis.X,
            invertDirection: Boolean = false,
        ): BarbellCenterTiltModule = BarbellCenterTiltModule(
            deviceId?.let { TiltSensorConfiguration(it, longitudinalAxis, invertDirection) },
        )
    }
}

private fun ImuData.controllerDeltaUs(referenceTimestampUs: Long): Long {
    val delta = controllerTimestampUs - referenceTimestampUs
    return if (controllerTimestampUs in 0..0xFFFF_FFFFL && referenceTimestampUs in 0..0xFFFF_FFFFL) {
        delta.toInt().toLong()
    } else delta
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
