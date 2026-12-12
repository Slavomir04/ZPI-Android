package com.example.zpi_android.domain.exercise

import kotlinx.serialization.Serializable

@Serializable
data class ExerciseResult(
    val version: Int = CURRENT_VERSION,
    val template: TemplateSnapshot,
    val sideAssignment: SideAssignment? = null,
    val simulated: Boolean = false,
    val startedAtEpochMs: Long,
    val finishedAtEpochMs: Long? = null,
    val sets: List<SetRecord> = emptyList(),
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

@Serializable
data class TemplateSnapshot(
    val templateId: String,
    val name: String,
    val settings: TrackingSettingsStep,
    val plannedSets: List<SetStep>,
)

/** `OffsetMs` values are relative to the start of the set. */
@Serializable
data class SetRecord(
    val setNumber: Int,
    val plannedReps: Int? = null,
    val plannedWeightKg: Double? = null,
    /** Detected repetition count; `null` means repetitions were not tracked. */
    val detectedReps: Int? = null,
    val correctedReps: Int? = null,
    /** Manual weight override; `null` uses the planned weight. */
    val correctedWeightKg: Double? = null,
    val startedAtEpochMs: Long,
    val durationMs: Long,
    /** Detected pauses, populated only when pause tracking was enabled. */
    val pauses: List<PauseRecord>? = null,
    val peakAccelerationMs2: Float? = null,
    val reps: List<RepRecord> = emptyList(),
    val symmetry: SymmetryRecord? = null,
    val trace: TraceRecord? = null,
    /** Range of sensor sample reception timestamps (µs) for this set. */
    val sampleRange: SampleRange? = null,
) {
    val effectiveReps: Int? get() = correctedReps ?: detectedReps

    val effectiveWeightKg: Double? get() = correctedWeightKg ?: plannedWeightKg

    val volumeKg: Double?
        get() {
            val reps = effectiveReps ?: return null
            val weight = effectiveWeightKg ?: return null
            return reps * weight
        }

    val totalPauseMs: Long? get() = pauses?.sumOf { it.durationMs }

    val isRepsCorrected: Boolean get() = correctedReps != null && correctedReps != detectedReps

    val isWeightCorrected: Boolean get() = correctedWeightKg != null && correctedWeightKg != plannedWeightKg
}

@Serializable
data class RepRecord(
    val number: Int,
    val startOffsetMs: Long,
    val endOffsetMs: Long,
    val peakAccelerationMs2: Float,
    /** Mean upward barbell velocity in m/s; null when it was not measured. */
    val meanConcentricVelocityMetersPerSecond: Double? = null,
    val peakConcentricVelocityMetersPerSecond: Double? = null,
    /** Mean speed of lowering the barbell in m/s, positive; null when it was not measured. */
    val meanEccentricVelocityMetersPerSecond: Double? = null,
    val peakEccentricVelocityMetersPerSecond: Double? = null,
    /** True when the velocity was only approximated: the module drifted too much or was not levelled after a break. */
    val concentricVelocityApproximate: Boolean = false,
    val eccentricVelocityApproximate: Boolean = false,
)

@Serializable
data class PauseRecord(
    val startOffsetMs: Long,
    val durationMs: Long,
)

/** Set symmetry: 0-100% (100 means identical). */
@Serializable
data class SymmetryRecord(
    val algorithmVersion: String,
    val isTestResult: Boolean,
    val reps: List<RepSymmetryRecord>,
) {
    val meanPercent: Double?
        get() = reps.takeIf { it.isNotEmpty() }?.map { it.symmetryPercent }?.average()
}

@Serializable
data class RepSymmetryRecord(
    val repNumber: Int,
    val symmetryPercent: Int,
    val dominantSide: BodySide? = null,
    /** Largest tilt of the barbell in degrees, with [dominantSide] its higher end; null in results of the velocity comparison. */
    val tiltDegrees: Double? = null,
)

/** Movement acceleration trace: maximum value in each intervalMs time window. */
@Serializable
data class TraceRecord(
    val intervalMs: Int,
    val left: List<Float>? = null,
    val right: List<Float>? = null,
    val combined: List<Float>? = null,
)

@Serializable
data class SampleRange(
    val firstReceptionUs: Long,
    val lastReceptionUs: Long,
)

/** Totals calculated from sets and excluded from persistence. */
data class ExerciseTotals(
    val setCount: Int,
    val totalReps: Int?,
    val totalVolumeKg: Double?,
    val totalSetDurationMs: Long,
    val exerciseDurationMs: Long?,
    val totalPauseMs: Long?,
    val maxAccelerationMs2: Float?,
    val meanSymmetryPercent: Double?,
    val symmetryIsTest: Boolean,
)

fun ExerciseResult.totals(): ExerciseTotals {
    val repsKnown = sets.mapNotNull { it.effectiveReps }
    val volumes = sets.mapNotNull { it.volumeKg }
    val pauses = sets.mapNotNull { it.totalPauseMs }
    val symmetryReps = sets.flatMap { it.symmetry?.reps.orEmpty() }
    return ExerciseTotals(
        setCount = sets.size,
        totalReps = repsKnown.takeIf { it.isNotEmpty() }?.sum(),
        totalVolumeKg = volumes.takeIf { it.isNotEmpty() }?.sum(),
        totalSetDurationMs = sets.sumOf { it.durationMs },
        exerciseDurationMs = finishedAtEpochMs?.let { it - startedAtEpochMs },
        totalPauseMs = pauses.takeIf { it.isNotEmpty() }?.sum(),
        maxAccelerationMs2 = sets.mapNotNull { it.peakAccelerationMs2 }.maxOrNull(),
        meanSymmetryPercent = symmetryReps.takeIf { it.isNotEmpty() }?.map { it.symmetryPercent }?.average(),
        symmetryIsTest = sets.any { it.symmetry?.isTestResult == true },
    )
}

fun ExerciseResult.withSet(updated: SetRecord): ExerciseResult =
    copy(sets = sets.map { if (it.setNumber == updated.setNumber) updated else it })
