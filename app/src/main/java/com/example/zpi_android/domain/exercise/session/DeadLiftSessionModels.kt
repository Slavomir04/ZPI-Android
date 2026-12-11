package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.SetCharts
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise_data.charts.ChartSimplifier
import com.example.zpi_android.domain.module.modules.phase.MovementPhase

/**
 * One deadlift repetition: pulling the barbell up from the floor and lowering it back.
 * Times are in ms from the start of the set. Velocities are null until the movement has ended
 * and when it could not be measured.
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
    /** False before the motion module is calibrated and when it has not been calibrated at a stop for long. */
    val isMotionReliable: Boolean = false,
    /** Epoch ms of the last data from the module when none has arrived for [DeadLiftSetTracker.DATA_GAP_MS]. */
    val dataMissingSinceMs: Long? = null,
) {
    val isSetInProgress: Boolean get() = setStartedAtMs != null
    val repetitionCount: Int get() = repetitions.size
}

/** Values of one quantity in time, in ms from the start of the set. */
data class MotionCurve(val timesOffsetMs: List<Long>, val values: List<Double>)

data class DeadLiftSetResult(
    val startedAtMs: Long,
    val durationMs: Long,
    val repetitions: List<Repetition>,
    val bottomPauses: List<BottomPause>,
    /** True when the module sent no data for a while; movements from that time have no velocity. */
    val hadDataGap: Boolean,
    /** Vertical velocity after drift removal; null when some movement could not be measured reliably. */
    val velocity: MotionCurve?,
    /** Vertical acceleration without gravity. */
    val acceleration: MotionCurve?,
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
        )
    },
)

fun DeadLiftSetResult.toSetCharts(setNumber: Int): SetCharts = SetCharts(
    setNumber = setNumber,
    velocity = velocity?.toChart(ChartKeys.VELOCITY, ChartSimplifier.VELOCITY_EPSILON),
    acceleration = acceleration?.toChart(ChartKeys.COMBINED, ChartSimplifier.ACCELERATION_EPSILON),
)

private fun MotionCurve.toChart(key: String, epsilon: Float): ChartData? {
    if (timesOffsetMs.size < 2) return null
    return ChartSimplifier.chart(
        timesMs = timesOffsetMs.toLongArray(),
        series = mapOf(key to FloatArray(values.size) { values[it].toFloat() }),
        epsilon = epsilon,
    )
}
