package com.example.zpi_android.domain.module.modules.motion.impl

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

internal val motionSampleOrder = compareBy<ImuData> { it.receptionTimestampUs }
    .thenBy { it.controllerTimestampUs }

internal class InertialTracker(private val configuration: InertialConfiguration) {
    var velocity = MotionVector3()
        private set
    var linearAcceleration = MotionVector3()
        private set
    var status = MotionStatus.INITIALIZING
        private set

    /** Component of [linearAcceleration] along gravity, upwards positive; 0 before calibration. */
    val verticalAcceleration: Double
        get() {
            val magnitude = gravity.magnitude
            if (magnitude == 0.0) return 0.0
            return (linearAcceleration.x * gravity.x + linearAcceleration.y * gravity.y + linearAcceleration.z * gravity.z) / magnitude
        }
    private var positionUncertaintyMeters = 0.0

    private var previous: ImuData? = null
    private var orientation = Rotation()
    private var gravity = MotionVector3()
    private var gyroscopeBias = MotionVector3()
    private var previousAngularVelocity = MotionVector3()
    private var previousAcceleration = MotionVector3()
    private var calibrationAnchor: MotionVector3? = null
    private var accelerationSum = MotionVector3()
    private var angularVelocitySum = MotionVector3()
    private var calibrationSamples = 0
    private var calibrationSeconds = 0.0
    private var stationarySeconds = 0.0
    private var velocityUncertainty = 0.0
    private var orientationUncertaintyRadians = 0.0

    private val accelerationBias = MotionVector3(
        configuration.accelerationBiasX, configuration.accelerationBiasY, configuration.accelerationBiasZ,
    )
    private val angularVelocityBias = MotionVector3(
        configuration.angularVelocityBiasX, configuration.angularVelocityBiasY, configuration.angularVelocityBiasZ,
    )
    private val accelerationAxisScale = MotionVector3(
        configuration.accelerationScaleX, configuration.accelerationScaleY, configuration.accelerationScaleZ,
    )
    private val angularVelocityAxisScale = MotionVector3(
        configuration.angularVelocityScaleX, configuration.angularVelocityScaleY, configuration.angularVelocityScaleZ,
    )

    private val errors = configuration.measurementErrors
    private val accelerationNoise = configuration.noiseSigmaMultiplier * errors.accelerationNoiseStdMetersPerSecondSquared
    private val accelerationTolerance = errors.accelerationOffsetMetersPerSecondSquared + accelerationNoise +
        errors.accelerationSensitivityErrorFraction * configuration.gravityMetersPerSecondSquared +
        errors.accelerationOffsetDriftMetersPerSecondSquaredPerCelsius * configuration.temperatureDeviationCelsius
    private val angularVelocityTolerance = (errors.angularVelocityOffsetDegreesPerSecond +
        configuration.noiseSigmaMultiplier * errors.angularVelocityNoiseStdDegreesPerSecond +
        errors.angularVelocityOffsetDriftDegreesPerSecondPerCelsius * configuration.temperatureDeviationCelsius) /
        (1.0 - errors.angularVelocitySensitivityErrorFraction)

    fun update(sample: ImuData) {
        val last = previous
        if (last != null && motionSampleOrder.compare(sample, last) <= 0) return
        if (status == MotionStatus.INTERRUPTED) return
        val accelerationScale = when (sample.accelRangeRaw) {
            0 -> 16384.0
            1 -> 8192.0
            2 -> 4096.0
            3 -> 2048.0
            else -> return interrupt()
        }
        val gyroscopeScale = when (sample.gyroRangeRaw) {
            0 -> 16.384
            1 -> 32.768
            2 -> 65.536
            3 -> 131.072
            4 -> 262.144
            else -> return interrupt()
        }
        if (sample.isSaturated()) return interrupt()
        if (status == MotionStatus.UNRELIABLE) return
        val elapsed = if (last == null) 0.0 else samplingIntervalSeconds(last, sample)
        if (elapsed < 0.0 || elapsed > configuration.maximumSampleIntervalSeconds) return interrupt()
        // Repeated controller samples delivered in separate BLE notifications must not be integrated twice.
        if (last != null && elapsed == 0.0) return
        previous = sample

        val acceleration = (MotionVector3(sample.accelX.toDouble(), sample.accelY.toDouble(), sample.accelZ.toDouble()) *
            (configuration.gravityMetersPerSecondSquared / accelerationScale) - accelerationBias)
            .scaledBy(accelerationAxisScale)
        val angularVelocity = (MotionVector3(sample.gyroX.toDouble(), sample.gyroY.toDouble(), sample.gyroZ.toDouble()) *
            (1.0 / gyroscopeScale) - angularVelocityBias)
            .scaledBy(angularVelocityAxisScale)

        if (status == MotionStatus.INITIALIZING) {
            calibrate(acceleration, angularVelocity, elapsed)
            return
        }

        val correctedAngularVelocity = angularVelocity - gyroscopeBias
        orientation = (orientation * Rotation.fromRotationVector(
            (previousAngularVelocity + correctedAngularVelocity) * (0.5 * elapsed * Math.PI / 180.0),
        )).normalized()
        previousAngularVelocity = correctedAngularVelocity
        var referenceAcceleration = orientation.rotate(acceleration)
        // Correct tilt only near gravity and during rotation, so sustained linear acceleration
        // is not absorbed into the gravity estimate.
        val gravityDifference = abs(referenceAcceleration.magnitude - gravity.magnitude)
        if (correctedAngularVelocity.magnitude > angularVelocityTolerance && gravityDifference < accelerationTolerance) {
            val confidence = 1.0 - gravityDifference / accelerationTolerance
            val weight = (1.0 - exp(-elapsed / configuration.gravityCorrectionTimeConstantSeconds)) * confidence
            orientation = (Rotation.align(referenceAcceleration, gravity, weight) * orientation).normalized()
            referenceAcceleration = orientation.rotate(acceleration)
        }
        var linear = referenceAcceleration - gravity

        val stationaryCandidate = linear.magnitude <= accelerationTolerance &&
            correctedAngularVelocity.magnitude <= angularVelocityTolerance
        stationarySeconds = if (stationaryCandidate) stationarySeconds + elapsed else 0.0
        if (stationarySeconds >= configuration.stationaryDurationSeconds) {
            // Zero velocity update prevents integrating stationary sensor noise indefinitely.
            velocity = MotionVector3()
            linearAcceleration = MotionVector3()
            previousAcceleration = MotionVector3()
            velocityUncertainty = 0.0
            status = MotionStatus.STATIONARY
            val weight = 1.0 - exp(-elapsed / configuration.gravityCorrectionTimeConstantSeconds)
            gyroscopeBias = gyroscopeBias * (1.0 - weight) + angularVelocity * weight
            // Correct roll/pitch only while stationary. Keep the reference axes and heading fixed.
            orientation = (Rotation.align(referenceAcceleration, gravity, weight) * orientation).normalized()
            previousAngularVelocity = angularVelocity - gyroscopeBias
            return
        }

        status = MotionStatus.TRACKING
        linear = MotionVector3(linear.x.withoutNoise(), linear.y.withoutNoise(), linear.z.withoutNoise())
        linearAcceleration = linear
        // Orientation drift leaks gravity into the linear acceleration estimate.
        orientationUncertaintyRadians += Math.toRadians(angularVelocityTolerance) * elapsed
        val accelerationUncertainty = accelerationTolerance +
            configuration.gravityMetersPerSecondSquared * orientationUncertaintyRadians
        val nextVelocityUncertainty = velocityUncertainty + accelerationUncertainty * elapsed
        positionUncertaintyMeters += (velocityUncertainty + nextVelocityUncertainty) * (0.5 * elapsed)
        velocityUncertainty = nextVelocityUncertainty
        if (positionUncertaintyMeters > configuration.maximumPositionUncertaintyMeters) {
            status = MotionStatus.UNRELIABLE
            velocity = MotionVector3()
            linearAcceleration = MotionVector3()
            return
        }
        val nextVelocity = velocity + (previousAcceleration + linear) * (0.5 * elapsed)
        velocity = nextVelocity
        previousAcceleration = linear
    }

    fun zeroVelocityUpdate() {
        velocity = MotionVector3()
        velocityUncertainty = 0.0
        previousAcceleration = linearAcceleration
    }

    private fun calibrate(acceleration: MotionVector3, angularVelocity: MotionVector3, elapsed: Double) {
        val nearGravity = abs(acceleration.magnitude - configuration.gravityMetersPerSecondSquared) <= accelerationTolerance
        val still = nearGravity && angularVelocity.magnitude <= angularVelocityTolerance
        val anchor = calibrationAnchor
        if (!still || (anchor != null && (acceleration - anchor).magnitude > accelerationTolerance)) {
            calibrationAnchor = null
            accelerationSum = MotionVector3()
            angularVelocitySum = MotionVector3()
            calibrationSamples = 0
            calibrationSeconds = 0.0
            return
        }
        if (anchor == null) calibrationAnchor = acceleration else calibrationSeconds += elapsed
        accelerationSum = accelerationSum + acceleration
        angularVelocitySum = angularVelocitySum + angularVelocity
        calibrationSamples++
        if (calibrationSamples >= 2 && calibrationSeconds + 1e-12 >= configuration.calibrationDurationSeconds) {
            // One stationary pose cannot separate accelerometer bias from gravity.
            gravity = accelerationSum * (1.0 / calibrationSamples)
            gyroscopeBias = angularVelocitySum * (1.0 / calibrationSamples)
            status = MotionStatus.STATIONARY
            stationarySeconds = configuration.stationaryDurationSeconds
        }
    }

    private fun Double.withoutNoise(): Double = if (abs(this) <= accelerationNoise) 0.0 else this

    private fun interrupt() {
        status = MotionStatus.INTERRUPTED
        velocity = MotionVector3()
        linearAcceleration = MotionVector3()
    }
}

/** 32-bit micros() wraps every ~71.6 min; reception time must never inflate the integration interval. */
private fun samplingIntervalSeconds(previous: ImuData, current: ImuData): Double {
    val delta = current.controllerTimestampUs - previous.controllerTimestampUs
    if (delta >= 0) return delta / 1_000_000.0
    val wrapped = if (previous.controllerTimestampUs in 0..0xFFFF_FFFFL &&
        current.controllerTimestampUs in 0..0xFFFF_FFFFL) delta + 0x1_0000_0000L else -1L
    return if (wrapped > 0) wrapped / 1_000_000.0 else -1.0
}

private fun ImuData.isSaturated(): Boolean = listOf(accelX, accelY, accelZ, gyroX, gyroY, gyroZ)
    .any { it == Short.MIN_VALUE || it == Short.MAX_VALUE }

/** Maps sensor coordinates to the fixed sensor axes at the initial stationary calibration. */
private data class Rotation(val w: Double = 1.0, val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0) {
    operator fun times(other: Rotation) = Rotation(
        w * other.w - x * other.x - y * other.y - z * other.z,
        w * other.x + x * other.w + y * other.z - z * other.y,
        w * other.y - x * other.z + y * other.w + z * other.x,
        w * other.z + x * other.y - y * other.x + z * other.w,
    )

    fun normalized(): Rotation {
        val norm = sqrt(w * w + x * x + y * y + z * z)
        return Rotation(w / norm, x / norm, y / norm, z / norm)
    }

    fun rotate(vector: MotionVector3): MotionVector3 {
        val imaginary = MotionVector3(x, y, z)
        val twiceCross = imaginary.cross(vector) * 2.0
        return vector + twiceCross * w + imaginary.cross(twiceCross)
    }

    companion object {
        fun align(from: MotionVector3, to: MotionVector3, weight: Double): Rotation {
            val cross = from.cross(to)
            val crossMagnitude = cross.magnitude
            val dot = from.x * to.x + from.y * to.y + from.z * to.z
            if (crossMagnitude < 1e-12) {
                if (dot >= 0.0) return Rotation()
                val perpendicular = from.cross(if (abs(from.x) < abs(from.z)) MotionVector3(1.0, 0.0, 0.0) else MotionVector3(0.0, 0.0, 1.0))
                return fromRotationVector(perpendicular * (Math.PI * weight / perpendicular.magnitude))
            }
            return fromRotationVector(cross * (atan2(crossMagnitude, dot) * weight / crossMagnitude))
        }

        fun fromRotationVector(vector: MotionVector3): Rotation {
            val angle = vector.magnitude
            if (angle < 1e-12) return Rotation()
            val scale = sin(angle / 2.0) / angle
            return Rotation(cos(angle / 2.0), vector.x * scale, vector.y * scale, vector.z * scale)
        }
    }
}
