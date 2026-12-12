package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartRange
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
    /** Measured repetitions whose velocity was only approximated. */
    val approximateReps: Int = 0,
) {
    val repsNote: String
        get() = "z $measuredReps ${if (measuredReps == 1) "powtórzenia" else "powtórzeń"}" +
            if (approximateReps > 0) " · przybliżone: $approximateReps" else ""
}

fun RepRecord.meanVelocity(direction: LiftDirection): Double? = when (direction) {
    LiftDirection.UP -> meanConcentricVelocityMetersPerSecond
    LiftDirection.DOWN -> meanEccentricVelocityMetersPerSecond
}

fun RepRecord.peakVelocity(direction: LiftDirection): Double? = when (direction) {
    LiftDirection.UP -> peakConcentricVelocityMetersPerSecond
    LiftDirection.DOWN -> peakEccentricVelocityMetersPerSecond
}

fun RepRecord.isVelocityApproximate(direction: LiftDirection): Boolean = when (direction) {
    LiftDirection.UP -> concentricVelocityApproximate
    LiftDirection.DOWN -> eccentricVelocityApproximate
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
        approximateReps = count { it.meanVelocity(direction) != null && it.isVelocityApproximate(direction) },
    )
}

/** Which repetitions have an approximate velocity, e.g. "w górę: 1, 3 · w dół: 2"; null when none. */
fun List<RepRecord>.approximateVelocityReps(): String? = LiftDirection.entries.mapNotNull { direction ->
    filter { it.meanVelocity(direction) != null && it.isVelocityApproximate(direction) }
        .takeIf { it.isNotEmpty() }
        ?.joinToString(prefix = "${direction.label}: ") { "${it.number}" }
}.takeIf { it.isNotEmpty() }?.joinToString(" · ")

/**
 * Indices of the points that draw [range]: from the last point at or before its start to the first one at or after
 * its end, because simplified charts keep few points inside a range. Null when that is less than two points.
 */
fun ChartData.pointsCovering(range: ChartRange): IntRange? {
    if (timesMs.size < 2) return null
    val first = timesMs.indexOfLast { it <= range.startMs }.coerceAtLeast(0)
    val last = timesMs.indexOfFirst { it >= range.endMs }.takeIf { it != -1 } ?: timesMs.lastIndex
    return (first..last).takeIf { last > first }
}
