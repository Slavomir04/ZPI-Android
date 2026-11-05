package com.example.zpi_android.domain.module.modules.phase

/** Acceleration thresholds are in g; phase confirmation times are in milliseconds. */
data class PhaseDetectorThresholds(
    val outboundAccelerationG: Double = 0.1,
    val returnAccelerationG: Double = 0.1,
    val restAccelerationG: Double = 0.1,
    val outboundDurationMs: Long = 20,
    val restDurationMs: Long = 150,
    val returnDurationMs: Long = 150,
) {
    init {
        require(outboundAccelerationG.isFinite() && outboundAccelerationG > 0.0)
        require(returnAccelerationG.isFinite() && returnAccelerationG > 0.0)
        require(restAccelerationG.isFinite() && restAccelerationG >= 0.0)
        require(restAccelerationG <= minOf(outboundAccelerationG, returnAccelerationG))
        require(outboundDurationMs >= 0 && returnDurationMs >= 0 && restDurationMs >= 0)
    }
}
