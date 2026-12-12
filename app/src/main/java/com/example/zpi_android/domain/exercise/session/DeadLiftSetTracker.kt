package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.RestPosition
import com.example.zpi_android.domain.module.modules.tilt.IBarbelTiltCenter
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
 * lying there cannot be lowered, so a lowering reported during a pause does not interrupt it. A lowering shorter
 * than [MIN_LOWERING_MS] that does not continue one already going on does not bring the barbell down: the stop
 * after it is no pause and the repetition goes on. A short pull from the floor without the acceleration of a real
 * one does not interrupt a pause either.
 *
 * Phases arrive late, but carry the time at which they started. Velocity of every module is tracked
 * separately in a [MotionTrack], which also measures the live velocity error of its module at every still stop.
 * Upward statistics use only positive velocities of the pull and downward ones only
 * negative velocities of the lowering, so a stop near a phase boundary does not lower the means. With two modules
 * the velocities, accelerations and curves of the set come from the module leading it, whose phases the set follows,
 * see [changeLeader]. Data of the other module may arrive later, so the phase boundaries of the leader would cut its
 * movements in the wrong places. With [sides] assigned the acceleration curves of both ends are kept.
 *
 * The symmetry of every pull, see [RepetitionSymmetry], comes from the tilt of the barbell at the leading module,
 * measured against its tilt on the floor just before the pull, so a module mounted askew does not count.
 */
internal class DeadLiftSetTracker(
    val startedAtMs: Long,
    deviceIds: List<String> = listOf(SINGLE_DEVICE),
    private val sides: SideAssignment? = null,
    leaderId: String = deviceIds.first(),
) {
    init {
        require(deviceIds.size in 1..MAX_DEVICES && deviceIds.distinct().size == deviceIds.size) { "One or two different modules required" }
        require(sides == null || deviceIds.toSet() == setOf(sides.leftDeviceId, sides.rightDeviceId)) { "Sides must name the modules" }
        require(leaderId in deviceIds) { "The leading module must be one of the modules" }
    }

    private class SideStats {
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

    /** @param floorTiltsBefore tilt of the barbell on the floor before the pull, for every module that measured it */
    private class RepetitionDraft(val startMs: Long, val floorTiltsBefore: Map<String, Double>) {
        var endMs = startMs
        val pulls = mutableListOf<LongRange>()
        val lowerings = mutableListOf<LongRange>()
        val bySide = HashMap<String, SideStats>()
        var symmetry: RepetitionSymmetry? = null
    }

    /** The set as it was before a pull from the floor started, to undo the pull. */
    private class FloorPull(
        val previous: RepetitionDraft?,
        val previousLowering: Boolean,
        val restStartMs: Long,
        val lastMovement: MovementPhase?,
        val pause: BottomPause?,
    )

    private val tracks: Map<String, MotionTrack> = deviceIds.associateWith { MotionTrack(startedAtMs) }
    private val tilts: Map<String, TiltTrack> = deviceIds.associateWith { TiltTrack() }
    private val primaryId = deviceIds.first()

    /** Tilt of the barbell lying on the floor before the last pull and at the start of the set, for every module. */
    private val floorTilts = HashMap<String, Double>()
    private val firstFloorTilts = HashMap<String, Double>()

    /** Leading module from each time on, in order. */
    private val leaders = mutableListOf(startedAtMs to leaderId)

    private var phase = MovementPhase.REST
    private var phaseStartMs = startedAtMs
    private var lastMovement: MovementPhase? = null
    private var movementStartMs: Long? = null
    private val repetitions = mutableListOf<RepetitionDraft>()
    private var current: RepetitionDraft? = null
    private var lowering = false
    private var loweringStartedNow = false
    private var floorPull: FloorPull? = null
    private val pauses = mutableListOf<BottomPause>()

    /** True while a confirmed stop lasts and the barbell stands still at every module still sending data; its velocity is then zero. */
    val isStillAtRest: Boolean
        get() {
            val newestMs = tracks.values.mapNotNull { it.lastSampleMs }.maxOrNull() ?: return false
            val alive = tracks.values.filter { track -> track.lastSampleMs?.let { newestMs - it <= DATA_GAP_MS } == true }
            return phase == MovementPhase.REST && alive.all { it.isStill }
        }

    /**
     * Where the barbell stands still at the module [deviceId]: lying on the floor, as its motion alone shows, see
     * [MotionTrack.liesOnTheFloor], or held up after a pull, as its motion and the phases both show; null while it
     * moves. Its phase detector cannot tell these stops apart by itself, see [IPhaseDetectorModule.setRestingAt].
     */
    fun restingAt(deviceId: String = primaryId): RestPosition? {
        val track = tracks[deviceId]?.takeIf { it.isSteady } ?: return null
        return when {
            track.liesOnTheFloor -> RestPosition.START
            phase == MovementPhase.REST && lastMovement == MovementPhase.OUTBOUND -> RestPosition.END
            else -> null
        }
    }

    fun onPhase(newPhase: MovementPhase, timestampMs: Long) {
        if (newPhase == MovementPhase.UNKNOWN || newPhase == phase) return
        if (timestampMs < startedAtMs - STALE_PHASE_MS) return
        val atMs = maxOf(timestampMs, phaseStartMs)
        if (undoMovementOnTheFloor(atMs) && newPhase == phase) return
        if (isLoweringOnTheFloor(newPhase, atMs)) return
        changePhase(newPhase, atMs)
    }

    /**
     * The phase detector can also mistake a small movement of a barbell lying on the floor, e.g. when the set is being
     * ended, for a pull. Such a pull lasts shorter than [MIN_PULL_MS] and the leading module measures less acceleration
     * than in any real one, or the barbell does not move up in it at [LIFT_VELOCITY], e.g. when it lands on the floor
     * after a lowering. It is undone and the pause on the floor goes on.
     * @return true when the pull from the floor ending at [endMs] was undone
     */
    private fun undoMovementOnTheFloor(endMs: Long): Boolean {
        if (phase != MovementPhase.OUTBOUND) return false
        val pull = floorPull ?: return false
        floorPull = null
        val track = tracks[leaderAt(phaseStartMs)] ?: return false
        val samples = track.samplesIn(phaseStartMs..endMs)
        if (samples.isEmpty()) return false
        val weak = endMs - phaseStartMs < MIN_PULL_MS && samples.maxOf { abs(it.accelerationY) } < MIN_PULL_ACCELERATION
        val notLifted = track.isMeasured &&
            track.samplesIn((phaseStartMs - LIFT_LOOKBACK_MS)..endMs).none { it.velocity >= LIFT_VELOCITY }
        if (!weak && !notLifted) return false
        current = pull.previous
        lowering = pull.previousLowering
        lastMovement = pull.lastMovement
        pull.pause?.let { pauses.remove(it) }
        phase = MovementPhase.REST
        phaseStartMs = pull.restStartMs
        movementStartMs = null
        return true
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
     * Tilt of the barbell at the module [deviceId] received at [timeMs], see [IBarbelTiltCenter]. Until the first pull
     * the barbell lies on the floor since the set started, which gives the first floor tilt.
     */
    fun onTilt(timeMs: Long, degrees: Double, deviceId: String = primaryId) {
        val track = tilts[deviceId] ?: return
        if (timeMs < startedAtMs) return
        track.add(timeMs, degrees)
        val onTheFloorSinceStart = phase == MovementPhase.REST && lastMovement == null
        if (deviceId !in floorTilts && onTheFloorSinceStart && timeMs - startedAtMs >= FIRST_FLOOR_TILT_MS) {
            track.levelIn(startedAtMs..timeMs)?.let { acceptFloorTilt(deviceId, it) }
        }
    }

    /** Tilt of the barbell now against its tilt on the floor before the last pull, positive when the right end is higher. */
    fun liveTilt(deviceId: String = primaryId): Double? {
        val floorTilt = floorTilts[deviceId] ?: return null
        return tilts[deviceId]?.latest?.minus(floorTilt)
    }

    /**
     * From [atMs] the module [deviceId] leads the set: values of repetitions ending later and the curves of the set
     * from then on come from it.
     */
    fun changeLeader(deviceId: String, atMs: Long) {
        require(deviceId in tracks) { "The leading module must be one of the modules" }
        if (leaders.last().second == deviceId) return
        leaders += maxOf(atMs, leaders.last().first) to deviceId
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
        undoMovementOnTheFloor(atMs)
        if (phase != MovementPhase.REST) changePhase(MovementPhase.REST, atMs)
        if (!lowering) current?.let(::count)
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
            velocity = leadingVelocity(tracks.mapValues { (_, track) -> track.velocityCurve(atMs) }, times),
            acceleration = if (bySide == null) {
                leadingCurve(tracks.mapValues { (_, track) -> track.accelerationCurve(atMs) }, times)
            } else {
                null
            },
            accelerationLeft = bySide?.get(BodySide.LEFT)?.let { resample(it, times) },
            accelerationRight = bySide?.get(BodySide.RIGHT)?.let { resample(it, times) },
            sides = sides,
        )
    }

    private fun changePhase(newPhase: MovementPhase, atMs: Long) {
        var pause: BottomPause? = null
        when (phase) {
            MovementPhase.OUTBOUND -> {
                current?.let {
                    it.pulls += phaseStartMs..atMs
                    it.endMs = atMs
                }
                lastMovement = MovementPhase.OUTBOUND
            }
            MovementPhase.RETURN -> {
                if (atMs - phaseStartMs >= MIN_LOWERING_MS || (lowering && !loweringStartedNow)) {
                    if (lowering) {
                        current?.let {
                            it.lowerings += phaseStartMs..atMs
                            it.endMs = atMs
                        }
                    }
                    lastMovement = MovementPhase.RETURN
                } else if (loweringStartedNow) {
                    lowering = false
                }
                loweringStartedNow = false
            }
            MovementPhase.REST -> if (newPhase == MovementPhase.OUTBOUND && lastMovement == MovementPhase.RETURN) {
                pause = BottomPause(phaseStartMs - startedAtMs, atMs - startedAtMs).also { pauses += it }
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
                    floorPull = null
                    if (phase == MovementPhase.REST) {
                        floorPull = FloorPull(current, lowering, phaseStartMs, lastMovement, pause)
                        measureFloorTilts(phaseStartMs, atMs)
                    }
                    current = RepetitionDraft(atMs, floorTilts.toMap())
                    lowering = false
                }
            }
            MovementPhase.RETURN -> {
                if (movementStartMs == null) movementStartMs = atMs
                val repetition = current
                if (repetition != null && !lowering) {
                    count(repetition)
                    lowering = true
                    loweringStartedNow = true
                }
            }
            MovementPhase.UNKNOWN -> Unit
        }
        phase = newPhase
        phaseStartMs = atMs
        tracks.values.forEach { it.onPhaseChanged() }
    }

    /** A repetition whose short lowering did not bring the barbell down is already counted. */
    private fun count(repetition: RepetitionDraft) {
        if (repetitions.lastOrNull() !== repetition) repetitions += repetition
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
                    corrected.times.indices.filter { corrected.times[it] in pull }.mapTo(stats.pullVelocities) { corrected.velocities[it] }
                }
                for (lowering in lowerings) {
                    corrected.times.indices.filter { corrected.times[it] in lowering && corrected.velocities[it] < 0.0 }
                        .mapTo(stats.loweringSpeeds) { -corrected.velocities[it] }
                }
            }
        }
        drafts.forEach { it.symmetry = it.measureTilt() }
    }

    /** Largest tilt of the barbell from the start of the pull until the lowering starts, at the module leading then. */
    private fun RepetitionDraft.measureTilt(): RepetitionSymmetry? {
        val deviceId = leaderAt(endMs)
        val floorTilt = floorTiltsBefore[deviceId] ?: return null
        val upEndMs = lowerings.firstOrNull()?.first ?: endMs
        return tilts.getValue(deviceId).largestDeviationIn(startMs..upEndMs, floorTilt)?.let(RepetitionSymmetry::of)
    }

    /** Tilt of the barbell lying on the floor from [restStartMs] until a pull starting at [pullStartMs], see [floorTilts]. */
    private fun measureFloorTilts(restStartMs: Long, pullStartMs: Long) {
        val window = maxOf(restStartMs, pullStartMs - FLOOR_TILT_WINDOW_MS)..(pullStartMs - FLOOR_TILT_MARGIN_MS)
        for ((deviceId, track) in tilts) track.levelIn(window)?.let { acceptFloorTilt(deviceId, it) }
    }

    /**
     * The barbell lies on the floor tilted as at the start of the set within [MAX_FLOOR_TILT_CHANGE_DEGREES]; a stop
     * tilted more, e.g. with one end held up, was no stop on the floor and keeps the previous floor tilt.
     */
    private fun acceptFloorTilt(deviceId: String, degrees: Double) {
        val first = firstFloorTilts.getOrPut(deviceId) { degrees }
        if (abs(degrees - first) <= MAX_FLOOR_TILT_CHANGE_DEGREES) floorTilts[deviceId] = degrees
    }

    /** Values of the module that led the set when the repetition ended. */
    private fun RepetitionDraft.toRepetition(number: Int): Repetition {
        val leading = bySide[leaderAt(endMs)]
        val pulling = leading?.takeIf { it.isMeasured }
        val lowering = leading?.takeIf { it.isLoweringMeasured }
        return Repetition(
            number = number,
            startOffsetMs = startMs - startedAtMs,
            endOffsetMs = endMs - startedAtMs,
            meanConcentricVelocityMetersPerSecond = pulling?.upward?.average(),
            peakConcentricVelocityMetersPerSecond = pulling?.upward?.max(),
            peakAccelerationMetersPerSecondSquared = leading?.peakAcceleration ?: 0.0,
            meanEccentricVelocityMetersPerSecond = lowering?.loweringSpeeds?.average(),
            peakEccentricVelocityMetersPerSecond = lowering?.loweringSpeeds?.max(),
            concentricApproximate = pulling?.pullApproximate == true,
            eccentricApproximate = lowering?.loweringApproximate == true,
            symmetry = symmetry,
        )
    }

    private fun leaderAt(timeMs: Long): String = (leaders.lastOrNull { it.first <= timeMs } ?: leaders.first()).second

    /**
     * Velocity of the set from the module leading it at each moment; a moment is approximate when that module only
     * approximated it and missing when it did not measure it or sent no data around it.
     */
    private fun leadingVelocity(curves: Map<String, VelocityCurve>, times: LongArray): MotionCurve? {
        val usable = curves.filterValues { it.times.size >= 2 }
        if (usable.isEmpty() || times.size < 2) return null
        val values = usable.mapValues { (_, curve) -> resample(curve.times to curve.values, times).values }
        val quality = usable.mapValues { (_, curve) -> qualityAt(curve, times) }
        val approximate = BooleanArray(times.size)
        val missing = BooleanArray(times.size)
        val velocities = times.indices.map { index ->
            val id = leaderAt(times[index])
            val curve = usable[id]
            val measured = curve != null && curve.isAround(times[index]) &&
                quality.getValue(id)[index] != VelocityQuality.MISSING
            missing[index] = !measured
            approximate[index] = measured && quality.getValue(id)[index] == VelocityQuality.APPROXIMATE
            if (measured) values.getValue(id)[index] else 0.0
        }
        return MotionCurve(
            timesOffsetMs = times.map { it - startedAtMs },
            values = velocities,
            approximateRangesMs = rangesWhere(approximate, times),
            missingRangesMs = rangesWhere(missing, times),
        )
    }

    /** True when the module sent data within [DATA_GAP_MS] of [timeMs], so its curve is not extended over a break. */
    private fun VelocityCurve.isAround(timeMs: Long): Boolean =
        timeMs >= times.first() - DATA_GAP_MS && timeMs <= times.last() + DATA_GAP_MS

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

    /** Values of the module leading the set at each of [times], or of another one when it has too few samples. */
    private fun leadingCurve(curves: Map<String, Pair<LongArray, DoubleArray>>, times: LongArray): MotionCurve? {
        val usable = curves.filterValues { it.first.size >= 2 }
        if (usable.isEmpty() || times.size < 2) return null
        val resampled = usable.mapValues { (_, curve) -> resample(curve, times).values }
        return MotionCurve(
            timesOffsetMs = times.map { it - startedAtMs },
            values = times.indices.map { index ->
                (resampled[leaderAt(times[index])] ?: resampled.values.first())[index]
            },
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

        /** Real lowerings of a deadlift last at least about a second; a shorter one is a twitch of the barbell held up. */
        const val MIN_LOWERING_MS = 400L

        /**
         * A pull from the floor shorter than this whose acceleration in m/s² stays under [MIN_PULL_ACCELERATION] only
         * moved the barbell lying there; real pulls accelerate it at several m/s².
         */
        const val MIN_PULL_MS = 500L
        const val MIN_PULL_ACCELERATION = 1.0

        /**
         * Speed in m/s that a lifted or lowered barbell reaches, unlike one only shifted on the floor: in recordings the
         * slowest pulls reached 0.3 m/s, while the live velocity of a barbell lying still drifted up to 0.16 m/s.
         */
        const val LIFT_VELOCITY = 0.2

        /** The phase detector may report a pull this much late, so its speed is searched from earlier. */
        const val LIFT_LOOKBACK_MS = 300L

        /** The barbell lies on the floor for at least this long after the set starts. */
        const val FIRST_FLOOR_TILT_MS = 300L

        /**
         * The floor tilt before a pull is the median of the stop before it, at most this long, until shortly before
         * the pull, which the phase detector may report somewhat late.
         */
        const val FLOOR_TILT_WINDOW_MS = 1_500L
        const val FLOOR_TILT_MARGIN_MS = 200L

        /** In recordings the floor tilt changed by up to 2.6° between stops. */
        const val MAX_FLOOR_TILT_CHANGE_DEGREES = 5.0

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
