package com.example.zpi_android.domain.module.modules.motion.impl

/**
 * Typical BMI270 errors: BST-BMI270-DS000-08, tables 2 and 3, pp. 12-14.
 * RMS noise assumes normal mode, sensor ODR 200 Hz, ±8 g, accel BW 80 Hz and gyro BW 74.6 Hz.
 * BLE refreshHz is independent of sensor ODR.
 */
data class ImuMeasurementErrors(
    val accelerationOffsetMetersPerSecondSquared: Double = 0.020 * 9.80665,
    val angularVelocityOffsetDegreesPerSecond: Double = 0.5,
    val accelerationNoiseStdMetersPerSecondSquared: Double = 0.00151 * 9.80665,
    val angularVelocityNoiseStdDegreesPerSecond: Double = 0.09,
    val accelerationSensitivityErrorFraction: Double = 0.004,
    /** Without firmware CRT; use 0.004 after verified CRT calibration. */
    val angularVelocitySensitivityErrorFraction: Double = 0.02,
    val accelerationOffsetDriftMetersPerSecondSquaredPerCelsius: Double = 0.00025 * 9.80665,
    val angularVelocityOffsetDriftDegreesPerSecondPerCelsius: Double = 0.015,
) {
    init {
        require(listOf(
            accelerationOffsetMetersPerSecondSquared, angularVelocityOffsetDegreesPerSecond,
            accelerationNoiseStdMetersPerSecondSquared, angularVelocityNoiseStdDegreesPerSecond,
            accelerationSensitivityErrorFraction, angularVelocitySensitivityErrorFraction,
            accelerationOffsetDriftMetersPerSecondSquaredPerCelsius,
            angularVelocityOffsetDriftDegreesPerSecondPerCelsius,
        ).all { it.isFinite() && it >= 0.0 }) { "Measurement errors must be non-negative and finite" }
        require(accelerationSensitivityErrorFraction < 1.0 && angularVelocitySensitivityErrorFraction < 1.0)
    }
}

data class InertialConfiguration(
    /**
     * Noise floors use max(datasheet RMS, measured per-axis standard deviation).
     * Recording: pobieranie_probek/czujnik_nieruchomo/18-57-27_2026-11-03.csv, 296 samples.
     */
    val measurementErrors: ImuMeasurementErrors = ImuMeasurementErrors(
        angularVelocityNoiseStdDegreesPerSecond = 0.102,
    ),
    /** Measured signed acceleration biases in sensor axes, in m/s². */
    val accelerationBiasX: Double = 0.0,
    val accelerationBiasY: Double = 0.0,
    val accelerationBiasZ: Double = 0.0,
    /** Measured signed angular velocity biases in sensor axes, in degrees/s. */
    val angularVelocityBiasX: Double = 0.0,
    val angularVelocityBiasY: Double = 0.0,
    val angularVelocityBiasZ: Double = 0.0,
    val accelerationScaleX: Double = 1.0,
    val accelerationScaleY: Double = 1.0,
    val accelerationScaleZ: Double = 1.0,
    val angularVelocityScaleX: Double = 1.0,
    val angularVelocityScaleY: Double = 1.0,
    val angularVelocityScaleZ: Double = 1.0,
    val gravityMetersPerSecondSquared: Double = 9.80665,
    val calibrationDurationSeconds: Double = 0.5,
    val stationaryDurationSeconds: Double = 0.3,
    val gravityCorrectionTimeConstantSeconds: Double = 0.5,
    val maximumSampleIntervalSeconds: Double = 0.5,
    /** Stop integrating when the indicative drift model exceeds this budget; not a guaranteed bound. */
    val maximumPositionUncertaintyMeters: Double = 1.0,
    val noiseSigmaMultiplier: Double = 3.0,
    /** No temperature is included in ImuData; supply the expected deviation from calibration. */
    val temperatureDeviationCelsius: Double = 0.0,
) {
    init {
        require(listOf(
            gravityMetersPerSecondSquared, calibrationDurationSeconds, stationaryDurationSeconds,
            gravityCorrectionTimeConstantSeconds, maximumSampleIntervalSeconds, maximumPositionUncertaintyMeters,
            noiseSigmaMultiplier,
        ).all { it.isFinite() && it > 0.0 }) { "Inertial time constants and scales must be positive and finite" }
        require(temperatureDeviationCelsius.isFinite() && temperatureDeviationCelsius >= 0.0)
        require(listOf(
            accelerationBiasX, accelerationBiasY, accelerationBiasZ,
            angularVelocityBiasX, angularVelocityBiasY, angularVelocityBiasZ,
        ).all { it.isFinite() }) { "Measurement biases must be finite" }
        require(listOf(
            accelerationScaleX, accelerationScaleY, accelerationScaleZ,
            angularVelocityScaleX, angularVelocityScaleY, angularVelocityScaleZ,
        ).all { it.isFinite() && it > 0.0 }) { "Measurement scales must be positive and finite" }
    }
}
