package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import kotlin.math.abs

/** Motion module output stamped with the epoch ms at which it was received. */
internal data class MotionSample(
    val timeMs: Long,
    val velocity: Double,
    val accelerationX: Double,
    val accelerationY: Double,
    val accelerationZ: Double,
    val reliable: Boolean,
)

internal data class SetSnapshot(
    val repetitions: List<Repetition>,
    val bottomPauses: List<BottomPause>,
    val currentBottomPauseStartOffsetMs: Long?,
)

/**
 * Deadlift rules for one set. OUTBOUND is the pull up from the floor, RETURN the lowering, REST a stop.
 * A repetition starts with a pull and is counted when lowering starts; a pull still in progress when the
 * set ends is counted too. Pauses are counted only on the floor, between lowering and the next pull.
 *
 * Phases arrive late, but carry the time at which they started. Velocity comes from the motion module,
 * which is calibrated again during every still stop, and its remaining drift is removed afterwards for every
 * movement between two stops: the velocity is set to 0 at both ends and the difference is removed linearly. Upward velocity statistics use only
 * positive velocities, so a stop near a phase boundary does not lower the mean.
 */
internal class DeadLiftSetTracker(val startedAtMs: Long) {

    private class RepetitionDraft(val startMs: Long) {
        var endMs = startMs
        val pulls = mutableListOf<LongRange>()
        val pullVelocities = mutableListOf<Double>()
        var velocityUnknown = false
        var peakAcceleration = 0.0
    }

    private class CorrectedMovement(val times: LongArray, val velocities: DoubleArray)

    private val samples = ArrayList<MotionSample>()
    private var phase = MovementPhase.REST
    private var phaseStartMs = startedAtMs
    private var lastMovement: MovementPhase? = null
    private var movementStartMs: Long? = null
    private val movements = mutableListOf<CorrectedMovement>()
    private var hasUncorrectedMovement = false
    private val dataGaps = mutableListOf<LongRange>()
    private var unmeasuredSinceMs: Long? = null
    private val repetitions = mutableListOf<RepetitionDraft>()
    private var current: RepetitionDraft? = null
    private var lowering = false
    private val pauses = mutableListOf<BottomPause>()
    private var restCalibratedAtMs: Long? = null

    /** True while a confirmed stop lasts and the barbell stands still; its velocity is then zero. */
    var isStillAtRest: Boolean = false
        private set

    fun onPhase(newPhase: MovementPhase, timestampMs: Long) {
        if (newPhase == MovementPhase.UNKNOWN || newPhase == phase) return
        if (timestampMs < startedAtMs - STALE_PHASE_MS) return
        changePhase(newPhase, maxOf(timestampMs, phaseStartMs))
    }

    fun onMotion(sample: MotionSample) {
        if (sample.timeMs < startedAtMs) return
        if (samples.isNotEmpty() && sample.timeMs < samples.last().timeMs) return
        samples.lastOrNull()?.let { previous ->
            if (sample.timeMs - previous.timeMs > DATA_GAP_MS) dataGaps += previous.timeMs..sample.timeMs
        }
        samples += sample
        isStillAtRest = phase == MovementPhase.REST && stillSincePhaseStart()
    }

    /**
     * True when the motion module should be calibrated again: during a confirmed stop, with the barbell
     * still for [STILL_WINDOW_MS], at most every [RECALIBRATION_INTERVAL_MS]. Calibration levels the module
     * again and sets its velocity to zero, so neither tilt nor velocity drift carries over to the next pull.
     */
    fun takeRestCalibration(): Boolean {
        if (!isStillAtRest) return false
        val nowMs = samples.last().timeMs
        val last = restCalibratedAtMs
        if (last != null && nowMs - last < RECALIBRATION_INTERVAL_MS) return false
        restCalibratedAtMs = nowMs
        unmeasuredSinceMs?.let { dataGaps += it..nowMs }
        unmeasuredSinceMs = null
        return true
    }

    /** Movements from [sinceMs] until the next rest calibration are left unmeasured. */
    fun beginUnmeasured(sinceMs: Long) {
        if (unmeasuredSinceMs == null) unmeasuredSinceMs = maxOf(sinceMs, startedAtMs)
    }

    private fun stillSincePhaseStart(): Boolean {
        val nowMs = samples.last().timeMs
        val window = samples.takeLastWhile { it.timeMs >= nowMs - STILL_WINDOW_MS }
        if (window.first().timeMs < phaseStartMs) return false
        if (window.last().timeMs - window.first().timeMs < STILL_WINDOW_MS * MIN_WINDOW_COVERAGE) return false
        return listOf(MotionSample::accelerationX, MotionSample::accelerationY, MotionSample::accelerationZ)
            .all { axis -> window.maxOf(axis) - window.minOf(axis) <= STILL_ACCELERATION_RANGE }
    }

    fun snapshot(): SetSnapshot = SetSnapshot(
        repetitions = repetitions.mapIndexed { index, draft -> draft.toRepetition(index + 1) },
        bottomPauses = pauses.toList(),
        currentBottomPauseStartOffsetMs = (phaseStartMs - startedAtMs)
            .takeIf { phase == MovementPhase.REST && lastMovement == MovementPhase.RETURN },
    )

    fun finish(endMs: Long): DeadLiftSetResult {
        val atMs = maxOf(endMs, phaseStartMs)
        if (phase != MovementPhase.REST) changePhase(MovementPhase.REST, atMs)
        if (!lowering) current?.let { repetitions += it }
        current = null
        val lastSampleMs = samples.lastOrNull()?.timeMs ?: startedAtMs
        if (atMs - lastSampleMs > DATA_GAP_MS) dataGaps += lastSampleMs..atMs
        unmeasuredSinceMs?.let { dataGaps += it..atMs }
        unmeasuredSinceMs = null
        val snapshot = snapshot()
        val setSamples = samples.filter { it.timeMs <= atMs }
        return DeadLiftSetResult(
            startedAtMs = startedAtMs,
            durationMs = atMs - startedAtMs,
            repetitions = snapshot.repetitions,
            bottomPauses = snapshot.bottomPauses,
            hadDataGap = dataGaps.isNotEmpty(),
            velocity = if (hasUncorrectedMovement) null else velocityCurve(setSamples),
            acceleration = MotionCurve(
                timesOffsetMs = setSamples.map { it.timeMs - startedAtMs },
                values = setSamples.map { it.accelerationY },
            ),
        )
    }

    private fun changePhase(newPhase: MovementPhase, atMs: Long) {
        when (phase) {
            MovementPhase.OUTBOUND -> {
                current?.let {
                    it.pulls += phaseStartMs..atMs
                    it.endMs = atMs
                }
                lastMovement = MovementPhase.OUTBOUND
            }
            MovementPhase.RETURN -> {
                if (lowering) current?.endMs = atMs
                lastMovement = MovementPhase.RETURN
            }
            MovementPhase.REST -> if (newPhase == MovementPhase.OUTBOUND && lastMovement == MovementPhase.RETURN) {
                pauses += BottomPause(phaseStartMs - startedAtMs, atMs - startedAtMs)
            }
            MovementPhase.UNKNOWN -> Unit
        }
        when (newPhase) {
            MovementPhase.REST -> {
                movementStartMs?.let { closeMovement(it, atMs) }
                movementStartMs = null
                restCalibratedAtMs = null
            }
            MovementPhase.OUTBOUND -> {
                if (movementStartMs == null) movementStartMs = atMs
                if (current == null || lowering) {
                    current = RepetitionDraft(atMs)
                    lowering = false
                }
            }
            MovementPhase.RETURN -> {
                if (movementStartMs == null) movementStartMs = atMs
                val repetition = current
                if (repetition != null && !lowering) {
                    repetitions += repetition
                    lowering = true
                }
            }
            MovementPhase.UNKNOWN -> Unit
        }
        phase = newPhase
        phaseStartMs = atMs
        isStillAtRest = false
    }

    private fun closeMovement(startMs: Long, endMs: Long) {
        val movementSamples = samples.filter { it.timeMs in startMs..endMs }
        val corrected = correctedMovement(startMs, endMs, movementSamples)
        if (corrected == null) hasUncorrectedMovement = true else movements += corrected
        for (draft in (repetitions + listOfNotNull(current)).distinct()) {
            val inMovement = movementSamples.filter { it.timeMs in draft.startMs..draft.endMs }
            if (inMovement.isEmpty()) continue
            draft.peakAcceleration = maxOf(draft.peakAcceleration, inMovement.maxOf { abs(it.accelerationY) })
            if (corrected == null) {
                draft.velocityUnknown = true
                continue
            }
            for (pull in draft.pulls.filter { it.first >= startMs && it.last <= endMs }) {
                corrected.times.indices
                    .filter { corrected.times[it] in pull }
                    .map { corrected.velocities[it] }
                    .filterTo(draft.pullVelocities) { it > 0.0 }
            }
        }
    }

    private fun correctedMovement(startMs: Long, endMs: Long, movementSamples: List<MotionSample>): CorrectedMovement? {
        if (movementSamples.size < 2 || movementSamples.any { !it.reliable }) return null
        if (movementSamples.first().timeMs - startMs > DATA_GAP_MS || endMs - movementSamples.last().timeMs > DATA_GAP_MS) {
            return null
        }
        if (dataGaps.any { it.first < endMs && it.last > startMs }) return null
        if (unmeasuredSinceMs?.let { it < endMs } == true) return null
        val startVelocity = velocityAt(startMs)
        val endVelocity = velocityAt(endMs)
        val spanMs = maxOf(endMs - startMs, 1L).toDouble()
        return CorrectedMovement(
            times = LongArray(movementSamples.size) { movementSamples[it].timeMs },
            velocities = DoubleArray(movementSamples.size) { index ->
                val sample = movementSamples[index]
                sample.velocity - (startVelocity + (endVelocity - startVelocity) * (sample.timeMs - startMs) / spanMs)
            },
        )
    }

    private fun velocityAt(timeMs: Long): Double {
        val after = samples.indexOfFirst { it.timeMs >= timeMs }
        if (after == -1) return samples.last().velocity
        if (after == 0) return samples.first().velocity
        val previous = samples[after - 1]
        val next = samples[after]
        val fraction = (timeMs - previous.timeMs).toDouble() / (next.timeMs - previous.timeMs)
        return previous.velocity + (next.velocity - previous.velocity) * fraction
    }

    private fun velocityCurve(setSamples: List<MotionSample>): MotionCurve {
        val corrected = HashMap<Long, Double>()
        for (movement in movements) movement.times.indices.forEach { corrected[movement.times[it]] = movement.velocities[it] }
        return MotionCurve(
            timesOffsetMs = setSamples.map { it.timeMs - startedAtMs },
            values = setSamples.map { corrected[it.timeMs] ?: 0.0 },
        )
    }

    private fun RepetitionDraft.toRepetition(number: Int): Repetition {
        val known = !velocityUnknown && pullVelocities.isNotEmpty()
        return Repetition(
            number = number,
            startOffsetMs = startMs - startedAtMs,
            endOffsetMs = endMs - startedAtMs,
            meanConcentricVelocityMetersPerSecond = pullVelocities.average().takeIf { known },
            peakConcentricVelocityMetersPerSecond = pullVelocities.maxOrNull()?.takeIf { known },
            peakAccelerationMetersPerSecondSquared = peakAcceleration,
        )
    }

    companion object {
        /** Phases older than the set start by more than this come from before calibration. */
        const val STALE_PHASE_MS = 500L
        /** Longer than the calibration window of the motion module, so it averages only a still barbell. */
        const val STILL_WINDOW_MS = 600L
        const val STILL_ACCELERATION_RANGE = 0.5
        const val RECALIBRATION_INTERVAL_MS = 1_000L
        private const val MIN_WINDOW_COVERAGE = 0.8

        /** A longer break between motion states means the module sent no data; movements across it are not measured. */
        const val DATA_GAP_MS = 500L
    }
}
