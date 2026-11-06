package com.example.zpi_android.domain.module.modules.repcounter.impl

/** Acceleration thresholds are in g; time thresholds are in milliseconds. */
data class DeadLiftRepCounterThresholds(
    val accelerationThresholdG: Double = 0.1,
    val restThresholdG: Double = 0.05,
    val phaseDurationMs: Long = 50,
    val restDurationMs: Long = 200,
    val maximumSampleGapMs: Long = 500,
) {
    init {
        require(accelerationThresholdG.isFinite() && accelerationThresholdG > 0.0)
        require(restThresholdG.isFinite() && restThresholdG >= 0.0 && restThresholdG < accelerationThresholdG)
        require(phaseDurationMs >= 0 && restDurationMs >= 0)
        require(maximumSampleGapMs > 0)
    }
}
