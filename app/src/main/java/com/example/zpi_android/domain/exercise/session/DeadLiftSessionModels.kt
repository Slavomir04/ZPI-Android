package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.ChartRange
import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.RepSymmetryRecord
import com.example.zpi_android.domain.exercise.SetCharts
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.SymmetryRecord
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise_data.charts.ChartSimplifier
import com.example.zpi_android.domain.module.modules.phase.MovementPhase

/**
 * One deadlift repetition: pulling the barbell up from the floor and lowering it back.
 * Times are in ms from the start of the set. Velocities are null until the movement has ended
 * and when it could not be measured; with two modules they come from the module leading the set.
 */
data class Repetition(
    val number: Int,
    val startOffsetMs: Long,
    val endOffsetMs: Long,
    val meanConcentricVelocityMetersPerSecond: Double?,
    val peakConcentricVelocityMetersPerSecond: Double?,
    val peakAccelerationMetersPerSecondSquared: Double,
    /** Speed of lowering the barbell in m/s, positive; null as the upward velocities. */
    val meanEccentricVelocityMetersPerSecond: Double? = null,
    val peakEccentricVelocityMetersPerSecond: Double? = null,
    /** Experimental; null when the leading module did not measure the tilt of the barbell during the pull. */
    val symmetry: RepetitionSymmetry? = null,
    /** True when the upward or downward velocities were only approximated, see [MotionTrack]. */
    val concentricApproximate: Boolean = false,
    val eccentricApproximate: Boolean = false,
)

/** Rest on the floor between lowering the barbell and the next pull, in ms from the start of the set. */
data class BottomPause(val startOffsetMs: Long, val endOffsetMs: Long) {
    val durationMs: Long get() = endOffsetMs - startOffsetMs
}

data class DeadLiftSessionState(
    /** Epoch ms of the set start; null when no set is in progress. */
    val setStartedAtMs: Long? = null,
    val phase: MovementPhase = MovementPhase.UNKNOWN,
    val repetitions: List<Repetition> = emptyList(),
    val bottomPauses: List<BottomPause> = emptyList(),
    /** Start of the pause on the floor that is still going on, in ms from the start of the set. */
    val currentBottomPauseStartOffsetMs: Long? = null,
    /** Current vertical barbell velocity from the motion module, upwards positive. */
    val velocityMetersPerSecond: Double = 0.0,
    /** False before a motion module is calibrated and when none has been calibrated at a stop for long. */
    val isMotionReliable: Boolean = false,
    /**
     * Tilt of the barbell now against its tilt on the floor before the last pull, in degrees, positive when the right
     * end is higher; null when no set is in progress or the module has not measured the barbell on the floor yet.
     */
    val tiltDegrees: Double? = null,
    /** Epoch ms of the last data from any module when none has arrived from all of them for [DeadLiftSetTracker.DATA_GAP_MS]. */
    val dataMissingSinceMs: Long? = null,
    /** Modules that have sent no data for [DeadLiftSetTracker.DATA_GAP_MS]. */
    val missingDeviceIds: Set<String> = emptySet(),
) {
    val isSetInProgress: Boolean get() = setStartedAtMs != null
    val repetitionCount: Int get() = repetitions.size
}

/** Values of one quantity in time, in ms from the start of the set. */
/** Ranges are in ms from the set start, like the times; outside them the velocity was measured. */
data class MotionCurve(
    val timesOffsetMs: List<Long>,
    val values: List<Double>,
    val approximateRangesMs: List<LongRange> = emptyList(),
    val missingRangesMs: List<LongRange> = emptyList(),
)

data class DeadLiftSetResult(
    val startedAtMs: Long,
    val durationMs: Long,
    val repetitions: List<Repetition>,
    val bottomPauses: List<BottomPause>,
    /** True when the module sent no data for a while; movements from that time have no or approximate velocity. */
    val hadDataGap: Boolean,
    /** Vertical velocity after drift removal, with approximate and missing movements marked. */
    val velocity: MotionCurve?,
    /** Vertical acceleration without gravity; with sides assigned it is given per side instead. */
    val acceleration: MotionCurve?,
    /** Null when the left module stopped sending data during the set. */
    val accelerationLeft: MotionCurve? = null,
    val accelerationRight: MotionCurve? = null,
    /** Sides of the two modules during the set; null with one module. */
    val sides: SideAssignment? = null,
)

fun DeadLiftSetResult.toSetRecord(
    setNumber: Int,
    planned: SetStep?,
    settings: TrackingSettingsStep,
): SetRecord = SetRecord(
    setNumber = setNumber,
    plannedReps = planned?.reps,
    plannedWeightKg = planned?.weightKg,
    detectedReps = repetitions.size.takeIf { settings.repCounting },
    startedAtEpochMs = startedAtMs,
    durationMs = durationMs,
    pauses = bottomPauses.map { PauseRecord(it.startOffsetMs, it.durationMs) }.takeIf { settings.pauseTracking },
    peakAccelerationMs2 = repetitions.maxOfOrNull { it.peakAccelerationMetersPerSecondSquared }?.toFloat(),
    reps = repetitions.map {
        RepRecord(
            number = it.number,
            startOffsetMs = it.startOffsetMs,
            endOffsetMs = it.endOffsetMs,
            peakAccelerationMs2 = it.peakAccelerationMetersPerSecondSquared.toFloat(),
            meanConcentricVelocityMetersPerSecond = it.meanConcentricVelocityMetersPerSecond,
            peakConcentricVelocityMetersPerSecond = it.peakConcentricVelocityMetersPerSecond,
            meanEccentricVelocityMetersPerSecond = it.meanEccentricVelocityMetersPerSecond,
            peakEccentricVelocityMetersPerSecond = it.peakEccentricVelocityMetersPerSecond,
            concentricVelocityApproximate = it.concentricApproximate,
            eccentricVelocityApproximate = it.eccentricApproximate,
        )
    },
    symmetry = if (settings.symmetryTracking) symmetryRecord() else null,
)

/** Repetitions without symmetry are left out, so a record without repetitions means it could not be measured. */
fun DeadLiftSetResult.symmetryRecord(): SymmetryRecord = SymmetryRecord(
    algorithmVersion = RepetitionSymmetry.ALGORITHM_VERSION,
    isTestResult = true,
    reps = repetitions.mapNotNull { repetition ->
        repetition.symmetry?.let { RepSymmetryRecord(repetition.number, it.percent, it.higherSide, it.tiltDegrees) }
    },
)

fun DeadLiftSetResult.toSetCharts(setNumber: Int): SetCharts = SetCharts(
    setNumber = setNumber,
    velocity = velocity?.let { curve ->
        curve.toChart(ChartKeys.VELOCITY, ChartSimplifier.VELOCITY_EPSILON)?.copy(
            approximateRanges = curve.approximateRangesMs.map { it.toChartRange() },
            missingRanges = curve.missingRangesMs.map { it.toChartRange() },
        )
    },
    acceleration = if (sides != null) {
        chartOf(mapOfNotNull(ChartKeys.LEFT to accelerationLeft, ChartKeys.RIGHT to accelerationRight), ChartSimplifier.ACCELERATION_EPSILON)
    } else {
        acceleration?.toChart(ChartKeys.COMBINED, ChartSimplifier.ACCELERATION_EPSILON)
    },
)

private fun MotionCurve.toChart(key: String, epsilon: Float): ChartData? = chartOf(mapOf(key to this), epsilon)

private fun LongRange.toChartRange(): ChartRange = ChartRange(first.toInt(), last.toInt())

/** Curves of one chart share the time axis of the set. */
private fun chartOf(curves: Map<String, MotionCurve>, epsilon: Float): ChartData? {
    val times = curves.values.firstOrNull()?.timesOffsetMs ?: return null
    if (times.size < 2 || curves.values.any { it.timesOffsetMs != times }) return null
    return ChartSimplifier.chart(
        timesMs = times.toLongArray(),
        series = curves.mapValues { (_, curve) -> FloatArray(curve.values.size) { curve.values[it].toFloat() } },
        epsilon = epsilon,
    )
}

private fun <K, V : Any> mapOfNotNull(vararg pairs: Pair<K, V?>): Map<K, V> =
    pairs.mapNotNull { (key, value) -> value?.let { key to it } }.toMap()
