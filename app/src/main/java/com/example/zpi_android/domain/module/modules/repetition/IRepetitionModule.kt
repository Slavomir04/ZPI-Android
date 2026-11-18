package com.example.zpi_android.domain.module.modules.repetition

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule

/**
 * Counts repetitions and bottom pauses from movement phases and computes vertical barbell velocity.
 * All times are in milliseconds of the sensor controller clock, the same clock as phase timestamps.
 */
interface IRepetitionModule : IModule<ImuData, RepetitionState> {
    /**
     * Set reference point while the barbell is still; starts a new set
     */
    fun calibrate()

    /**
     * Ends the set: closes the movement still in progress at the newest sample, assuming the barbell stopped
     * @return final state
     */
    fun finish(): RepetitionState
}

data class RepetitionState(
    val repetitions: List<Repetition> = emptyList(),
    val bottomPauses: List<BottomPause> = emptyList(),
    /** Vertical velocity in m/s at [velocityAtMs], upwards positive; trails the newest sample by the phase decision delay. */
    val velocityMetersPerSecond: Double = 0.0,
    val velocityAtMs: Long? = null,
) {
    val repetitionCount: Int get() = repetitions.size
}

/**
 * One full cycle: away from the starting position and back.
 * Velocities describe the concentric (upward) part; null when it could not be measured reliably.
 */
data class Repetition(
    val number: Int,
    val startMs: Long,
    val endMs: Long,
    val meanConcentricVelocityMetersPerSecond: Double?,
    val peakConcentricVelocityMetersPerSecond: Double?,
)

data class BottomPause(val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = endMs - startMs
}
