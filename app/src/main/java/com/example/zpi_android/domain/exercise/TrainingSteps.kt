package com.example.zpi_android.domain.exercise

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("Set")
data class SetStep(
    val reps: Int? = null,
    val weightKg: Double? = null,
) : ExerciseStep

@Serializable
@SerialName("TrackingSettings")
data class TrackingSettingsStep(
    val movementDynamics: Boolean = true,
    val repCounting: Boolean = true,
    val pauseTracking: Boolean = false,
    val pauseThresholdMillis: Int = DEFAULT_PAUSE_THRESHOLD_MILLIS,
    val pauseSoundAlert: Boolean = true,
    val symmetryTracking: Boolean = false,
    /** Countdown before each set's calibration, in seconds; 0 starts calibration immediately. */
    val prepCountdownSeconds: Int = 0,
    /** Beeps during the countdown and at the start and end of calibration. */
    val preparationSounds: Boolean = true,
) : ExerciseStep {

    val hasAnyMeasurement: Boolean
        get() = movementDynamics || repCounting || pauseTracking || symmetryTracking

    val visibleStatistics: Set<MotionAnalysis>
        get() = buildSet {
            if (movementDynamics) add(MotionAnalysis.DYNAMICS)
            if (repCounting) add(MotionAnalysis.REPS)
            if (pauseTracking) add(MotionAnalysis.PAUSES)
            if (symmetryTracking) add(MotionAnalysis.SYMMETRY)
        }

    val requiredAnalyses: Set<MotionAnalysis>
        get() = buildSet {
            addAll(visibleStatistics)
            if (symmetryTracking) {
                add(MotionAnalysis.REPS)
                add(MotionAnalysis.DYNAMICS)
            }
        }

    val requiredActiveDevices: Int
        get() = if (symmetryTracking) SYMMETRY_DEVICE_COUNT else 1

    companion object {
        const val DEFAULT_PAUSE_THRESHOLD_MILLIS = 5_000
        val PAUSE_THRESHOLD_SECONDS_RANGE = 1..600
        const val SYMMETRY_DEVICE_COUNT = 2
        val PREP_COUNTDOWN_SECONDS_RANGE = 0..15
    }
}

enum class MotionAnalysis {
    REPS,
    DYNAMICS,
    PAUSES,
    SYMMETRY,
}
