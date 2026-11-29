package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import kotlin.math.abs

internal data class SetSnapshot(
    val repetitions: List<Repetition>,
    val bottomPauses: List<BottomPause>,
    val currentBottomPauseStartOffsetMs: Long?,
)

/**
 * Deadlift rules for one set. OUTBOUND is the pull up from the floor, RETURN the lowering, REST a stop.
 * A repetition starts with a pull and is counted when lowering starts; a pull still in progress when the
 * set ends is counted too. Pauses are counted only on the floor, between lowering and the next pull; a barbell
 * lying there cannot be lowered, so a lowering reported during a pause does not interrupt it.
 *
 * Phases arrive late, but carry the time at which they started. Velocity of every module is tracked
 * separately in a [MotionTrack], which also measures the live velocity error of its module at every still stop.
 * Upward statistics use only positive velocities of the pull and downward ones only
 * negative velocities of the lowering, so a stop near a phase boundary does not lower the means. With two modules the velocity of a repetition is the mean of the modules that
 * measured it, and with [sides] assigned its [RepetitionSymmetry] compares both ends of the barbell; a repetition
 * that one of them did not measure, or only approximated, has no symmetry.
 */
internal class DeadLiftSetTracker(
    val startedAtMs: Long,
    deviceIds: List<String> = listOf(SINGLE_DEVICE),
    private val sides: SideAssignment? = null,
) {
    init {
        require(deviceIds.size in 1..MAX_DEVICES && deviceIds.distinct().size == deviceIds.size) { "One or two different modules required" }
        require(sides == null || deviceIds.toSet() == setOf(sides.leftDeviceId, sides.rightDeviceId)) { "Sides must name the modules" }
    }

    private class SideStats {
        val pullTimes = mutableListOf<Long>()
        val pullVelocities = mutableListOf<Double>()
        val loweringSpeeds = mutableListOf<Double>()
        var pullUnknown = false
        var loweringUnknown = false
        var pullApproximate = false
        var loweringApproximate = false
        var peakAcceleration = 0.0
        val upward: List<Double> get() = pullVelocities.filter { it > 0.0 }
        val isMeasured: Boolean get() = !pullUnknown && upward.isNotEmpty()
        val isLoweringMeasured: Boolean get() = !loweringUnknown && loweringSpeeds.isNotEmpty()
    }

    private class RepetitionDraft(val startMs: Long) {
        var endMs = startMs
        val pulls = mutableListOf<LongRange>()
        val lowerings = mutableListOf<LongRange>()
        val bySide = HashMap<String, SideStats>()
        var symmetry: RepetitionSymmetry? = null
    }

    private val tracks: Map<String, MotionTrack> = deviceIds.associateWith { MotionTrack(startedAtMs) }
    private val primaryId = deviceIds.first()
    private var phase = MovementPhase.REST
    private var phaseStartMs = startedAtMs
    private var lastMovement: MovementPhase? = null
    private var movementStartMs: Long? = null
    private val repetitions = mutableListOf<RepetitionDraft>()
    private var current: RepetitionDraft? = null
    private var lowering = false
    private val pauses = mutableListOf<BottomPause>()

    /** True while a confirmed stop lasts and the barbell stands still at every module still sending data; its velocity is then zero. */
    val isStillAtRest: Boolean
        get() {
            val newestMs = tracks.values.mapNotNull { it.lastSampleMs }.maxOrNull() ?: return false
            val alive = tracks.values.filter { track -> track.lastSampleMs?.let { newestMs - it <= DATA_GAP_MS } == true }
            return phase == MovementPhase.REST && alive.all { it.isStill }
        }

    fun onPhase(newPhase: MovementPhase, timestampMs: Long) {
        if (newPhase == MovementPhase.UNKNOWN || newPhase == phase) return
        if (timestampMs < startedAtMs - STALE_PHASE_MS) return
        val atMs = maxOf(timestampMs, phaseStartMs)
        if (isLoweringOnTheFloor(newPhase, atMs)) return
        changePhase(newPhase, atMs)
    }

    /**
     * The phase detector can mistake a small movement of a barbell lying on the floor, e.g. setting up for the next
     * pull, for a lowering. A stop shorter than [MIN_FLOOR_STOP_MS] may still be a pause in the middle of lowering.
     */
    private fun isLoweringOnTheFloor(newPhase: MovementPhase, atMs: Long): Boolean =
        newPhase == MovementPhase.RETURN && phase == MovementPhase.REST && lastMovement == MovementPhase.RETURN &&
            atMs - phaseStartMs >= MIN_FLOOR_STOP_MS

    fun onMotion(sample: MotionSample, deviceId: String = primaryId) {
        tracks[deviceId]?.add(sample, phaseStartMs, atRest = phase == MovementPhase.REST)
    }

    /**
     * True when the motion module of [deviceId] should be calibrated again: during a confirmed stop, with the
     * barbell still for [STILL_WINDOW_MS], at most every [RECALIBRATION_INTERVAL_MS]. Calibration levels the module
     * again and sets its velocity to zero, so neither tilt nor velocity drift carries over to the next pull.
     */
    fun takeRestCalibration(deviceId: String = primaryId): Boolean = tracks[deviceId]?.takeRestCalibration() == true

    /** Movements of [deviceId] from [sinceMs] until its next rest calibration are left unmeasured. */
    fun beginUnmeasured(sinceMs: Long, deviceId: String = primaryId) {
        tracks[deviceId]?.beginUnmeasured(sinceMs)
    }

    /**
     * Live velocity error of the module of [deviceId] at its last still stop, zero at its last rest calibration;
     * null before the first one and after a break in its data.
     */
    fun zeroPoint(deviceId: String = primaryId): ZeroPoint? = tracks[deviceId]?.zeroPoint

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
        tracks.values.forEach { it.finish(atMs) }
        val snapshot = snapshot()
        val times = tracks.values.map { it.accelerationCurve(atMs).first }.maxBy { it.size }
        val bySide = sides?.let { mapOf(BodySide.LEFT to it.leftDeviceId, BodySide.RIGHT to it.rightDeviceId) }
            ?.mapValues { (_, deviceId) -> tracks.getValue(deviceId).accelerationCurve(atMs).takeIf { it.covers(times) } }
        return DeadLiftSetResult(
            startedAtMs = startedAtMs,
            durationMs = atMs - startedAtMs,
            repetitions = snapshot.repetitions,
            bottomPauses = snapshot.bottomPauses,
            hadDataGap = tracks.values.any { it.hadDataGap },
            velocity = averageVelocity(tracks.values.map { it.velocityCurve(atMs) }.filter { it.covers(times) }, times),
            acceleration = if (bySide == null) averageCurve(tracks.values.map { it.accelerationCurve(atMs) }, times) else null,
            accelerationLeft = bySide?.get(BodySide.LEFT)?.let { resample(it, times) },
            accelerationRight = bySide?.get(BodySide.RIGHT)?.let { resample(it, times) },
            sides = sides,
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
                if (lowering) {
                    current?.let {
                        it.lowerings += phaseStartMs..atMs
                        it.endMs = atMs
                    }
                }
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
                tracks.values.forEach { it.onRestStarted(atMs) }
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
        tracks.values.forEach { it.onPhaseChanged() }
    }

    private fun closeMovement(startMs: Long, endMs: Long) {
        val drafts = (repetitions + listOfNotNull(current)).distinct()
        for ((deviceId, track) in tracks) {
            val corrected = track.closeMovement(startMs, endMs)
            val movementSamples = track.samplesIn(startMs..endMs)
            for (draft in drafts) {
                val inMovement = movementSamples.filter { it.timeMs in draft.startMs..draft.endMs }
                if (inMovement.isEmpty()) continue
                val stats = draft.bySide.getOrPut(deviceId) { SideStats() }
                stats.peakAcceleration = maxOf(stats.peakAcceleration, inMovement.maxOf { abs(it.accelerationY) })
                val pulls = draft.pulls.filter { it.first >= startMs && it.last <= endMs }
                val lowerings = draft.lowerings.filter { it.first >= startMs && it.last <= endMs }
                if (corrected == null) {
                    if (pulls.isNotEmpty()) stats.pullUnknown = true
                    if (lowerings.isNotEmpty()) stats.loweringUnknown = true
                    continue
                }
                if (corrected.approximate) {
                    if (pulls.isNotEmpty()) stats.pullApproximate = true
                    if (lowerings.isNotEmpty()) stats.loweringApproximate = true
                }
                for (pull in pulls) {
                    corrected.times.indices.filter { corrected.times[it] in pull }.forEach {
                        stats.pullTimes += corrected.times[it]
                        stats.pullVelocities += corrected.velocities[it]
                    }
                }
                for (lowering in lowerings) {
                    corrected.times.indices.filter { corrected.times[it] in lowering && corrected.velocities[it] < 0.0 }
                        .mapTo(stats.loweringSpeeds) { -corrected.velocities[it] }
                }
            }
        }
        if (sides != null) drafts.forEach { it.symmetry = it.measureSymmetry(sides) }
    }

    private fun RepetitionDraft.measureSymmetry(sides: SideAssignment): RepetitionSymmetry? {
        val left = bySide[sides.leftDeviceId]?.takeIf { it.isMeasured && !it.pullApproximate } ?: return null
        val right = bySide[sides.rightDeviceId]?.takeIf { it.isMeasured && !it.pullApproximate } ?: return null
        return RepetitionSymmetry.of(TimedVelocities(left.pullTimes, left.pullVelocities), TimedVelocities(right.pullTimes, right.pullVelocities))
    }

    private fun RepetitionDraft.toRepetition(number: Int): Repetition {
        val pulling = tracks.keys.mapNotNull { id -> bySide[id]?.takeIf { it.isMeasured } }
        val lowering = tracks.keys.mapNotNull { id -> bySide[id]?.takeIf { it.isLoweringMeasured } }
        return Repetition(
            number = number,
            startOffsetMs = startMs - startedAtMs,
            endOffsetMs = endMs - startedAtMs,
            meanConcentricVelocityMetersPerSecond = pulling.map { it.upward.average() }.takeIf { it.isNotEmpty() }?.average(),
            peakConcentricVelocityMetersPerSecond = pulling.map { it.upward.max() }.takeIf { it.isNotEmpty() }?.average(),
            peakAccelerationMetersPerSecondSquared = bySide.values.maxOfOrNull { it.peakAcceleration } ?: 0.0,
            meanEccentricVelocityMetersPerSecond = lowering.map { it.loweringSpeeds.average() }.takeIf { it.isNotEmpty() }?.average(),
            peakEccentricVelocityMetersPerSecond = lowering.map { it.loweringSpeeds.max() }.takeIf { it.isNotEmpty() }?.average(),
            concentricApproximate = pulling.any { it.pullApproximate },
            eccentricApproximate = lowering.any { it.loweringApproximate },
            symmetry = symmetry,
        )
    }

    /**
     * Velocity of the set as the mean of the modules that measured each moment; a moment is approximate when
     * any of them only approximated it and missing when none measured it.
     */
    private fun averageVelocity(curves: List<VelocityCurve>, times: LongArray): MotionCurve? {
        val usable = curves.filter { it.times.size >= 2 }
        if (usable.isEmpty() || times.size < 2) return null
        val values = usable.map { resample(it.times to it.values, times).values }
        val quality = usable.map { qualityAt(it, times) }
        val approximate = BooleanArray(times.size)
        val missing = BooleanArray(times.size)
        val average = times.indices.map { index ->
            val measuring = usable.indices.filter { quality[it][index] != VelocityQuality.MISSING }
            missing[index] = measuring.isEmpty()
            approximate[index] = measuring.any { quality[it][index] == VelocityQuality.APPROXIMATE }
            if (measuring.isEmpty()) 0.0 else measuring.map { values[it][index] }.average()
        }
        return MotionCurve(
            timesOffsetMs = times.map { it - startedAtMs },
            values = average,
            approximateRangesMs = rangesWhere(approximate, times),
            missingRangesMs = rangesWhere(missing, times),
        )
    }

    /** Quality of [curve] at each of [times], taken from its last sample at or before it. */
    private fun qualityAt(curve: VelocityCurve, times: LongArray): List<VelocityQuality> {
        var current = 0
        return times.map { time ->
            while (current + 1 < curve.times.size && curve.times[current + 1] <= time) current++
            curve.quality[current]
        }
    }

    /** Ranges, in ms from the set start, of the consecutive [times] at which [flags] is set. */
    private fun rangesWhere(flags: BooleanArray, times: LongArray): List<LongRange> {
        val ranges = mutableListOf<LongRange>()
        var start = -1
        for (index in 0..flags.size) {
            val set = index < flags.size && flags[index]
            if (set && start == -1) start = index
            if (!set && start != -1) {
                ranges += (times[start] - startedAtMs)..(times[index - 1] - startedAtMs)
                start = -1
            }
        }
        return ranges
    }

    /** True when the curve spans [times], so resampling it does not invent values for a module that stopped. */
    private fun Pair<LongArray, DoubleArray>.covers(times: LongArray): Boolean {
        if (first.size < 2 || times.isEmpty()) return false
        return first.first() - times.first() <= DATA_GAP_MS && times.last() - first.last() <= DATA_GAP_MS
    }

    private fun VelocityCurve.covers(times: LongArray): Boolean = (this.times to values).covers(times)

    private fun averageCurve(curves: List<Pair<LongArray, DoubleArray>>, times: LongArray): MotionCurve? {
        val usable = curves.filter { it.first.size >= 2 }
        if (usable.isEmpty() || times.size < 2) return null
        val resampled = usable.map { resample(it, times) }
        return MotionCurve(
            timesOffsetMs = resampled.first().timesOffsetMs,
            values = times.indices.map { index -> resampled.map { it.values[index] }.average() },
        )
    }

    /** Values of [curve] at [times] by linear interpolation; outside the curve its first or last value. */
    private fun resample(curve: Pair<LongArray, DoubleArray>, times: LongArray): MotionCurve {
        val (sourceTimes, sourceValues) = curve
        var next = 0
        val values = times.map { time ->
            while (next < sourceTimes.size && sourceTimes[next] < time) next++
            when {
                next == 0 -> sourceValues.first()
                next == sourceTimes.size -> sourceValues.last()
                sourceTimes[next] == time -> sourceValues[next]
                else -> {
                    val fraction = (time - sourceTimes[next - 1]).toDouble() / (sourceTimes[next] - sourceTimes[next - 1])
                    sourceValues[next - 1] + (sourceValues[next] - sourceValues[next - 1]) * fraction
                }
            }
        }
        return MotionCurve(times.map { it - startedAtMs }, values)
    }

    companion object {
        /** Identifier of the module when the set is measured with one. */
        const val SINGLE_DEVICE = "module"
        const val MAX_DEVICES = 2

        /** Phases older than the set start by more than this come from before calibration. */
        const val STALE_PHASE_MS = 500L

        /** After a stop this long following a lowering the barbell lies on the floor. */
        const val MIN_FLOOR_STOP_MS = 500L

        /** Longer than the calibration window of the motion module, so it averages only a still barbell. */
        const val STILL_WINDOW_MS = 600L
        const val STILL_ACCELERATION_RANGE = 0.5
        const val RECALIBRATION_INTERVAL_MS = 1_000L

        /** Shortest stillness at a stop that measures the live velocity error of a module. */
        const val ZERO_POINT_WINDOW_MS = 200L

        /** The phase detector may report the start of a stop this much late, so stillness is searched from earlier. */
        const val ZERO_POINT_LOOKBACK_MS = 200L

        /** A longer break between motion states means the module sent no data; movements across it are not measured. */
        const val DATA_GAP_MS = 500L

        /**
         * Largest velocity error in m/s that a module may gather during one movement, seen as its velocity at the
         * stop that ends it. The linear correction removes it; a larger one means the module lost its orientation or
         * the stop was not a real one, so the movement is only approximated.
         */
        const val MAX_MOVEMENT_DRIFT = 1.0

        /** A still stop at most this far from a movement anchors the velocity of the movement when it is approximated. */
        const val STILL_ANCHOR_REACH_MS = 400L

        /** Mean and highest speed in m/s that an approximated movement of a deadlift can plausibly have. */
        val PLAUSIBLE_MEAN_SPEED = 0.05..2.5
        const val MAX_PLAUSIBLE_SPEED = 3.5
    }
}
