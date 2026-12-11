package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.SetRecord

/** Direction of the barbell: pulling it up or lowering it. */
enum class LiftDirection(val label: String) {
    UP("w górę"),
    DOWN("w dół"),
}

/** Speeds in m/s, positive in both directions; null when no repetition was measured. */
data class VelocityStats(
    val mean: Double?,
    val peak: Double?,
    val measuredReps: Int,
)

fun RepRecord.meanVelocity(direction: LiftDirection): Double? = when (direction) {
    LiftDirection.UP -> meanConcentricVelocityMetersPerSecond
    LiftDirection.DOWN -> meanEccentricVelocityMetersPerSecond
}

fun RepRecord.peakVelocity(direction: LiftDirection): Double? = when (direction) {
    LiftDirection.UP -> peakConcentricVelocityMetersPerSecond
    LiftDirection.DOWN -> peakEccentricVelocityMetersPerSecond
}

fun SetRecord.velocityStats(direction: LiftDirection): VelocityStats = reps.velocityStats(direction)

/** Mean over all measured repetitions of the exercise, so longer sets weigh more. */
fun ExerciseResult.velocityStats(direction: LiftDirection): VelocityStats = sets.flatMap { it.reps }.velocityStats(direction)

private fun List<RepRecord>.velocityStats(direction: LiftDirection): VelocityStats {
    val means = mapNotNull { it.meanVelocity(direction) }
    return VelocityStats(
        mean = means.takeIf { it.isNotEmpty() }?.average(),
        peak = mapNotNull { it.peakVelocity(direction) }.maxOrNull(),
        measuredReps = means.size,
    )
}
