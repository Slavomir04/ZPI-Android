package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.SetRecord

/** Mean of the measured repetitions' mean upward velocities; null when none was measured. */
val SetRecord.meanConcentricVelocity: Double?
    get() = reps.mapNotNull { it.meanConcentricVelocityMetersPerSecond }.takeIf { it.isNotEmpty() }?.average()

val SetRecord.peakConcentricVelocity: Double?
    get() = reps.mapNotNull { it.peakConcentricVelocityMetersPerSecond }.maxOrNull()

val SetRecord.measuredVelocityReps: Int
    get() = reps.count { it.meanConcentricVelocityMetersPerSecond != null }

/** Mean over all measured repetitions of the exercise, so longer sets weigh more. */
val ExerciseResult.meanConcentricVelocity: Double?
    get() = sets.flatMap { set -> set.reps.mapNotNull { it.meanConcentricVelocityMetersPerSecond } }
        .takeIf { it.isNotEmpty() }?.average()

val ExerciseResult.peakConcentricVelocity: Double?
    get() = sets.mapNotNull { it.peakConcentricVelocity }.maxOrNull()
