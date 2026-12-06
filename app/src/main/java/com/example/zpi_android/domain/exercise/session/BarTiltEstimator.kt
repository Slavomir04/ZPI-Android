package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.data.ImuData
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Tilt of the barbell from the raw data of one module, in degrees, positive when the right end is higher.
 *
 * A module mounted as the mounting guide shows has its Z axis along the barbell, pointing to the left end. The angle
 * of that axis to the horizontal follows from the accelerometer only while the barbell does not accelerate: lifting it
 * off the floor and putting it down shake it, which the accelerometer alone shows as a tilt of several degrees. So
 * the angle is integrated from the gyroscope and only pulled towards the accelerometer angle, with the time constant
 * [ACCELEROMETER_TIME_CONSTANT_S], while the accelerometer measures close to 1 g. The gyroscope offset is learnt
 * while the module stands still.
 */
internal class BarTiltEstimator {
    /** Tilt after the last sample; null before the first one. */
    var degrees: Double? = null
        private set

    private var zAxisElevation = 0.0
    private var lastTimestampUs: Long? = null
    private val gyroOffset = DoubleArray(3)

    /** @return the tilt after [sample], or the previous one when the sample cannot be used */
    fun add(sample: ImuData): Double? {
        if (sample.accelRangeRaw !in 0..3 || sample.gyroRangeRaw !in 0..4) return degrees
        val accelLsbPerG = ACCEL_LSB_PER_G_AT_2G / (1 shl sample.accelRangeRaw)
        val ax = sample.accelX / accelLsbPerG
        val ay = sample.accelY / accelLsbPerG
        val az = sample.accelZ / accelLsbPerG
        val force = sqrt(ax * ax + ay * ay + az * az)
        if (force < MIN_FORCE_G) return degrees
        val horizontal = hypot(ax, ay)
        val accelerometerElevation = Math.toDegrees(atan2(az, horizontal))
        val stepUs = lastTimestampUs?.let { (sample.controllerTimestampUs - it) and 0xFFFF_FFFFL }
        lastTimestampUs = sample.controllerTimestampUs
        if (degrees == null || stepUs == null || stepUs > MAX_STEP_US) {
            zAxisElevation = accelerometerElevation
        } else if (stepUs > 0) {
            val dt = stepUs / 1e6
            val gyroLsbPerDps = GYRO_LSB_PER_DPS_AT_2000 * (1 shl sample.gyroRangeRaw)
            val rotation = doubleArrayOf(sample.gyroX / gyroLsbPerDps, sample.gyroY / gyroLsbPerDps, sample.gyroZ / gyroLsbPerDps)
            val rotationDps = sqrt(rotation.sumOf { it * it })
            if (abs(force - 1) < STILL_FORCE_G && rotationDps < STILL_ROTATION_DPS) {
                val weight = minOf(1.0, dt / GYRO_OFFSET_TIME_CONSTANT_S)
                for (axis in 0..2) gyroOffset[axis] += (rotation[axis] - gyroOffset[axis]) * weight
            }
            if (horizontal > 0.0) {
                // Elevation rate: rotation about Z × up, the horizontal axis across the barbell.
                val rate = ((rotation[0] - gyroOffset[0]) * -ay + (rotation[1] - gyroOffset[1]) * ax) / horizontal
                zAxisElevation += rate * dt
            }
            if (abs(force - 1) < STEADY_FORCE_G) {
                zAxisElevation += dt / (ACCELEROMETER_TIME_CONSTANT_S + dt) * (accelerometerElevation - zAxisElevation)
            }
        }
        return (RIGHT_END_UP_PER_Z_AXIS_UP * zAxisElevation).also { degrees = it }
    }

    /** After a break in data the barbell may have moved, so the next sample starts from the accelerometer again. */
    fun reset() {
        degrees = null
        lastTimestampUs = null
    }

    companion object {
        /** The Z axis points to the left end, so the right end is higher when it points down. */
        const val RIGHT_END_UP_PER_Z_AXIS_UP = -1.0

        const val ACCELEROMETER_TIME_CONSTANT_S = 0.5

        /** The accelerometer angle is trusted while the measured force differs from 1 g by less than this. */
        const val STEADY_FORCE_G = 0.1

        /** The module stands still when the force differs from 1 g by less than this and it turns slower than that. */
        const val STILL_FORCE_G = 0.03
        const val STILL_ROTATION_DPS = 3.0
        const val GYRO_OFFSET_TIME_CONSTANT_S = 2.0

        /** A longer step between samples means missing data; the angle starts from the accelerometer again. */
        const val MAX_STEP_US = 100_000L

        private const val MIN_FORCE_G = 0.2
        private const val ACCEL_LSB_PER_G_AT_2G = 16_384.0
        private const val GYRO_LSB_PER_DPS_AT_2000 = 16.384
    }
}
