package com.example.zpi_android.domain.module.modules.motion.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.motion.IMotionModule
import com.example.zpi_android.domain.module.modules.motion.MotionState
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Velocity [m/s] and linear acceleration [m/s^2] in the frame set by [calibrate].
 * Calibration averages the latest window of supplied stationary samples.
 * Y points up, X follows the sensor's X projection (or Z when X is vertical).
 * Reliability uses an estimated drift from typical datasheet errors, not a guaranteed bound.
 * @param maximumVelocityTolerance allowed estimated velocity error in m/s.
 */
class Bmi270MotionModule(
    private val maximumVelocityTolerance: Double,
    private val calibrationWindowSeconds: Double,
) : IMotionModule {

    init {
        require(maximumVelocityTolerance.isFinite() && maximumVelocityTolerance >= 0.0)
        require(calibrationWindowSeconds.isFinite() && calibrationWindowSeconds > 0.0)
    }

    private var state = MotionState()
    private var lastSample: ImuData? = null
    private var calibrated = false
    private var axisX = Vector3(1.0, 0.0, 0.0)
    private var axisY = Vector3(0.0, 1.0, 0.0)
    private var axisZ = Vector3(0.0, 0.0, 1.0)
    private var gravityMagnitude = Gravity
    private var gyroBias = Vector3()
    private var lastAngularVelocity = Vector3()
    private var orientationError = 0.0
    private var velocityError = 0.0

    override fun zeroVelocityUpdate() {
        velocityError = 0.0
        state = state.copy(
            velX = 0.0,
            velY = 0.0,
            velZ = 0.0,
            estimationStatus = if (calibrated) MotionStatus.TRACKING else MotionStatus.UNRELIABLE,
        )
    }

    override fun calibrate(samples: List<ImuData>) {
        if (samples.isEmpty()) return
        val deviceId = lastSample?.deviceId ?: samples.first().deviceId
        require(samples.all { it.deviceId == deviceId }) { "Calibration requires samples from device $deviceId" }
        val first = samples.firstOrNull { it.controllerTimestampUs >= 0 } ?: return
        val window = ArrayDeque<ImuData>()
        for (sample in orderedSamples(samples, first.controllerTimestampUs)) {
            if (sample.accelRangeRaw !in 0..3 || sample.gyroRangeRaw !in 0..4) continue
            if (sampleDeltaUs(sample, window.lastOrNull()) == null) continue
            window.addLast(sample)
            while (window.size > 1 && controllerDeltaUs(
                    sample.controllerTimestampUs, window.first().controllerTimestampUs,
                ) / 1_000_000.0 > calibrationWindowSeconds) {
                window.removeFirst()
            }
        }
        val latest = window.lastOrNull() ?: return
        val acceleration = window.fold(Vector3()) { sum, sample -> sum + sample.acceleration() } *
            (1.0 / window.size)
        val magnitude = acceleration.length()
        if (magnitude <= 1e-9) return
        val angularBias = window.fold(Vector3()) { sum, sample -> sum + sample.angularVelocity() } *
            (1.0 / window.size)
        val angularVelocity = latest.angularVelocity() - angularBias

        axisY = acceleration * (1.0 / magnitude)
        val horizontal = if (abs(axisY.x) < 0.9) Vector3(1.0, 0.0, 0.0) else Vector3(0.0, 0.0, 1.0)
        val projected = horizontal - axisY * horizontal.dot(axisY)
        axisX = projected * (1.0 / projected.length())
        axisZ = axisX.cross(axisY)
        gravityMagnitude = magnitude
        gyroBias = angularBias
        lastAngularVelocity = angularVelocity
        lastSample = latest
        orientationError = 0.0
        velocityError = 0.0
        calibrated = true
        state = MotionState(estimationStatus = MotionStatus.TRACKING)
    }

    override fun update(data: List<ImuData>): MotionState {
        if (data.isEmpty()) return state
        val referenceTimestampUs = lastSample?.controllerTimestampUs ?: data.first().controllerTimestampUs
        for (sample in orderedSamples(data, referenceTimestampUs)) {
            val deltaUs = sampleDeltaUs(sample, lastSample) ?: continue

            val measuredAcceleration = sample.acceleration()
            val angularVelocity = sample.angularVelocity() - gyroBias
            lastSample = sample
            if (!calibrated) continue

            val dt = deltaUs / 1_000_000.0
            rotateAxes((lastAngularVelocity + angularVelocity) * (-0.5 * dt))
            val acceleration = Vector3(
                axisX.dot(measuredAcceleration),
                axisY.dot(measuredAcceleration) - gravityMagnitude,
                axisZ.dot(measuredAcceleration),
            )

            val accelerationMagnitude = measuredAcceleration.length()
            val accelerationError = sqrt(3.0) * (AccelerationOffset + getAccLSB(sample.accelRangeRaw) / 2) +
                AccelerationSensitivityError * accelerationMagnitude
            val gyroError = sqrt(3.0) * (GyroOffset + getGyroLSB(sample.gyroRangeRaw) / 2) +
                GyroSensitivityError * angularVelocity.length()
            val previousOrientationError = orientationError
            orientationError += gyroError * dt
            velocityError += (accelerationError + accelerationMagnitude *
                minOf(2.0, (previousOrientationError + orientationError) / 2)) * dt

            state = MotionState(
                velX = state.velX + (state.accX + acceleration.x) * dt / 2,
                velY = state.velY + (state.accY + acceleration.y) * dt / 2,
                velZ = state.velZ + (state.accZ + acceleration.z) * dt / 2,
                accX = acceleration.x,
                accY = acceleration.y,
                accZ = acceleration.z,
                estimationStatus = if (velocityError > maximumVelocityTolerance)
                    MotionStatus.UNRELIABLE else MotionStatus.TRACKING,
            )
            lastAngularVelocity = angularVelocity
        }
        return state
    }

    override fun getState(): MotionState = state

    override fun reset(): MotionState {
        lastSample = null
        calibrated = false
        axisX = Vector3(1.0, 0.0, 0.0)
        axisY = Vector3(0.0, 1.0, 0.0)
        axisZ = Vector3(0.0, 0.0, 1.0)
        gravityMagnitude = Gravity
        gyroBias = Vector3()
        lastAngularVelocity = Vector3()
        orientationError = 0.0
        velocityError = 0.0
        state = MotionState()
        return state
    }

    private fun orderedSamples(samples: List<ImuData>, referenceTimestampUs: Long): List<ImuData> =
        samples.sortedWith(
            compareBy<ImuData> { it.receptionTimestampUs }
                .thenBy { controllerDeltaUs(it.controllerTimestampUs, referenceTimestampUs) },
        )

    private fun sampleDeltaUs(sample: ImuData, previous: ImuData?): Long? {
        if (sample.controllerTimestampUs < 0) return null
        if (previous == null) return 0L
        val deltaUs = controllerDeltaUs(sample.controllerTimestampUs, previous.controllerTimestampUs)
        return deltaUs.takeIf { it > 0 && sample.receptionTimestampUs >= previous.receptionTimestampUs }
    }

    private fun rotateAxes(rotation: Vector3) {
        val angle = rotation.length()
        if (angle == 0.0) return
        val axis = rotation * (1.0 / angle)
        val sine = sin(angle)
        val cosine = cos(angle)
        fun rotate(vector: Vector3): Vector3 = vector * cosine + axis.cross(vector) * sine +
            axis * (axis.dot(vector) * (1 - cosine))
        axisX = rotate(axisX)
        axisY = rotate(axisY)
        axisZ = rotate(axisZ)
    }

    private fun ImuData.acceleration(): Vector3 =
        Vector3(accelX.toDouble(), accelY.toDouble(), accelZ.toDouble()) * getAccLSB(accelRangeRaw)

    private fun ImuData.angularVelocity(): Vector3 =
        Vector3(gyroX.toDouble(), gyroY.toDouble(), gyroZ.toDouble()) * getGyroLSB(gyroRangeRaw)

    private companion object {
        const val Gravity: Double = 9.80665
        // BST-BMI270-DS000, tables 2/3 (pp. 12/14): typical offsets and sensitivity errors.
        const val AccelerationOffset: Double = 0.020 * Gravity
        const val AccelerationSensitivityError: Double = 0.004
        const val GyroOffset: Double = 0.5 * PI / 180.0
        const val GyroSensitivityError: Double = 0.02

        // SI units per LSB: m/s^2 and rad/s, respectively.
        fun getAccLSB(range: Int): Double = Gravity / when (range) {
            0 -> 16_384.0
            1 -> 8_192.0
            2 -> 4_096.0
            3 -> 2_048.0
            else -> throw IllegalArgumentException("Invalid Acc range ($range)")
        }

        fun getGyroLSB(range: Int): Double = PI / 180.0 / when (range) {
            0 -> 16.384
            1 -> 32.768
            2 -> 65.536
            3 -> 131.072
            4 -> 262.144
            else -> throw IllegalArgumentException("Invalid Gyro range ($range)")
        }

        fun controllerDeltaUs(timestampUs: Long, previousUs: Long): Long {
            val delta = timestampUs - previousUs
            return if (timestampUs in 0..0xFFFF_FFFFL && previousUs in 0..0xFFFF_FFFFL)
                delta.toInt().toLong() else delta
        }
    }
}
