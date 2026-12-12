package com.example.zpi_android.domain.module.modules.tilt

enum class ImuAxis { X, Y, Z }

data class TiltSensorConfiguration(
    val deviceId: String,
    val longitudinalAxis: ImuAxis = ImuAxis.X,
    val invertDirection: Boolean = false,
) {
    init {
        require(deviceId.isNotBlank()) { "deviceId must not be blank" }
    }
}

data class TiltSensorState(
    val configuration: TiltSensorConfiguration? = null,
    /** Absolute inclination in [-90, 90] degrees; null when gravity cannot be measured. */
    val rawTiltDegrees: Double? = null,
    val calibrationOffsetDegrees: Double? = null,
    /** Reception time of the last sample used for the tilt estimate, in monotonic microseconds. */
    val lastUpdatedAtUs: Long? = null,
) {
    val isCalibrated: Boolean get() = calibrationOffsetDegrees != null

    /** Inclination relative to the calibrated position, or absolute inclination before calibration. */
    val tiltDegrees: Double? get() = rawTiltDegrees?.minus(calibrationOffsetDegrees ?: 0.0)
}
