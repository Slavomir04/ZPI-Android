package com.example.zpi_android.domain.exercise.session

import kotlin.math.abs

/** Motion module output stamped with the epoch ms at which it was received. */
internal data class MotionSample(
    val timeMs: Long,
    val velocity: Double,
    val accelerationX: Double,
    val accelerationY: Double,
    val accelerationZ: Double,
)

/**
 * Velocity of one movement after drift removal, at the times of the samples taken during it; [approximate] when
 * the drift could not be removed at both ends.
 */
internal class CorrectedMovement(val times: LongArray, val velocities: DoubleArray, val approximate: Boolean = false)

/** How the velocity at a sample of the set was measured; outside movements the barbell rests, so it is [MEASURED]. */
internal enum class VelocityQuality { MEASURED, APPROXIMATE, MISSING }

/** Corrected velocity of a module at its samples, with the quality of each. */
internal class VelocityCurve(val times: LongArray, val values: DoubleArray, val quality: List<VelocityQuality>)

/** Velocity a motion module showed while the barbell stood still, so its live velocity error, at [atMs]. */
internal data class ZeroPoint(val velocity: Double, val atMs: Long)

/**
 * Data of one measuring module during a set: its samples, breaks in its data and the movements whose velocity
 * could be corrected. Drift is removed for every movement between two stops: the velocity is set to 0 at both
 * ends and the difference is removed linearly. The barbell stands still at both ends, so the velocity the module
 * shows there is its real error.
 *
 * When the error exceeds [DeadLiftSetTracker.MAX_MOVEMENT_DRIFT], or the module was not levelled again after a
 * break, the velocity is only approximated: from the end at which the barbell really stood still, or from both
 * ends when both or neither did. An approximation with speeds a deadlift cannot have, and a movement during a
 * break, stay unmeasured.
 *
 * The same error is measured live as a [zeroPoint] at every stop in which the barbell stands still for
 * [DeadLiftSetTracker.ZERO_POINT_WINDOW_MS]. Stops are reported late, so a stop is searched from shortly before
 * its start, also when the barbell has already moved on.
 */
internal class MotionTrack(private val startedAtMs: Long) {
    val samples = ArrayList<MotionSample>()
    val movements = mutableListOf<CorrectedMovement>()
    private val missingMovements = mutableListOf<LongRange>()
    var isStill = false
        private set

    /** True while the barbell has stood still for [DeadLiftSetTracker.STILL_WINDOW_MS], whatever the phase. */
    var isSteady = false
        private set

    /**
     * True until the barbell moves up at [DeadLiftSetTracker.LIFT_VELOCITY] and again after it moves down so. Where it
     * is after a break in the data is unknown, so it counts as lifted until it moves down again.
     */
    var liesOnTheFloor = true
        private set

    var zeroPoint: ZeroPoint? = null
        private set

    private val dataGaps = mutableListOf<LongRange>()
    private var unmeasuredSinceMs: Long? = null
    private var restCalibratedAtMs: Long? = null

    /** Samples before this time show the module before its last levelling or break, so they give no zero point. */
    private var zeroPointFloorMs = startedAtMs
    private var zeroPointSearchFromMs = startedAtMs

    val hadDataGap: Boolean get() = dataGaps.isNotEmpty() || unmeasuredSinceMs != null

    /** False from a break in the data until the next rest calibration, while the live velocity is not trusted. */
    val isMeasured: Boolean get() = unmeasuredSinceMs == null
    val lastSampleMs: Long? get() = samples.lastOrNull()?.timeMs

    fun add(sample: MotionSample, phaseStartMs: Long, atRest: Boolean) {
        if (sample.timeMs < startedAtMs) return
        val previous = samples.lastOrNull()
        if (previous != null && sample.timeMs < previous.timeMs) return
        if (previous != null && sample.timeMs - previous.timeMs > DeadLiftSetTracker.DATA_GAP_MS) {
            dataGaps += previous.timeMs..sample.timeMs
        }
        samples += sample
        if (unmeasuredSinceMs == null && sample.velocity >= DeadLiftSetTracker.LIFT_VELOCITY) liesOnTheFloor = false
        if (unmeasuredSinceMs == null && sample.velocity <= -DeadLiftSetTracker.LIFT_VELOCITY) liesOnTheFloor = true
        val steadySinceMs = steadySinceMs()
        isSteady = steadySinceMs != null
        isStill = atRest && steadySinceMs != null && steadySinceMs >= phaseStartMs
        if (atRest) stillWindowEndingAt(samples.lastIndex, zeroPointSearchFromMs)?.let(::takeZeroPoint)
    }

    fun onPhaseChanged() {
        isStill = false
    }

    fun onRestStarted(restStartMs: Long) {
        restCalibratedAtMs = null
        zeroPointSearchFromMs = maxOf(restStartMs - DeadLiftSetTracker.ZERO_POINT_LOOKBACK_MS, zeroPointFloorMs)
        for (end in samples.indices.reversed()) {
            if (samples[end].timeMs - DeadLiftSetTracker.ZERO_POINT_WINDOW_MS < zeroPointSearchFromMs) break
            val point = stillWindowEndingAt(end, zeroPointSearchFromMs) ?: continue
            takeZeroPoint(point)
            break
        }
    }

    fun takeRestCalibration(): Boolean {
        if (!isStill) return false
        val nowMs = samples.last().timeMs
        val last = restCalibratedAtMs
        if (last != null && nowMs - last < DeadLiftSetTracker.RECALIBRATION_INTERVAL_MS) return false
        restCalibratedAtMs = nowMs
        unmeasuredSinceMs?.let { dataGaps += it..nowMs }
        unmeasuredSinceMs = null
        zeroPoint = ZeroPoint(0.0, nowMs)
        zeroPointFloorMs = nowMs + 1
        zeroPointSearchFromMs = zeroPointFloorMs
        return true
    }

    fun beginUnmeasured(sinceMs: Long) {
        if (unmeasuredSinceMs == null) unmeasuredSinceMs = maxOf(sinceMs, startedAtMs)
        liesOnTheFloor = false
        zeroPoint = null
        zeroPointFloorMs = (lastSampleMs ?: startedAtMs) + 1
        zeroPointSearchFromMs = maxOf(zeroPointSearchFromMs, zeroPointFloorMs)
    }

    fun finish(endMs: Long) {
        val lastMs = lastSampleMs ?: startedAtMs
        if (endMs - lastMs > DeadLiftSetTracker.DATA_GAP_MS) dataGaps += lastMs..endMs
        unmeasuredSinceMs?.let { dataGaps += it..endMs }
        unmeasuredSinceMs = null
    }

    /** Corrects the movement between [startMs] and [endMs]; null when it cannot be measured. */
    fun closeMovement(startMs: Long, endMs: Long): CorrectedMovement? {
        val corrected = correctedMovement(startMs, endMs, samplesIn(startMs..endMs))
        if (corrected == null) missingMovements += startMs..endMs else movements += corrected
        return corrected
    }

    fun samplesIn(range: LongRange): List<MotionSample> = samples.filter { it.timeMs in range }

    /** Corrected velocity at every sample until [endMs]; zero outside movements and in movements without data. */
    fun velocityCurve(endMs: Long): VelocityCurve {
        val corrected = HashMap<Long, Pair<Double, VelocityQuality>>()
        for (movement in movements) {
            val quality = if (movement.approximate) VelocityQuality.APPROXIMATE else VelocityQuality.MEASURED
            movement.times.indices.forEach { corrected[movement.times[it]] = movement.velocities[it] to quality }
        }
        val setSamples = samples.filter { it.timeMs <= endMs }
        return VelocityCurve(
            times = LongArray(setSamples.size) { setSamples[it].timeMs },
            values = DoubleArray(setSamples.size) { corrected[setSamples[it].timeMs]?.first ?: 0.0 },
            quality = setSamples.map { sample ->
                corrected[sample.timeMs]?.second
                    ?: if (missingMovements.any { sample.timeMs in it }) VelocityQuality.MISSING else VelocityQuality.MEASURED
            },
        )
    }

    fun accelerationCurve(endMs: Long): Pair<LongArray, DoubleArray> {
        val setSamples = samples.filter { it.timeMs <= endMs }
        return LongArray(setSamples.size) { setSamples[it].timeMs } to
            DoubleArray(setSamples.size) { setSamples[it].accelerationY }
    }

    /** Start of the window of [DeadLiftSetTracker.STILL_WINDOW_MS] ending at the last sample; null when the barbell moved in it. */
    private fun steadySinceMs(): Long? {
        val nowMs = samples.last().timeMs
        val window = samples.takeLastWhile { it.timeMs >= nowMs - DeadLiftSetTracker.STILL_WINDOW_MS }
        if (window.last().timeMs - window.first().timeMs < DeadLiftSetTracker.STILL_WINDOW_MS * MIN_WINDOW_COVERAGE) return null
        return window.first().timeMs.takeIf { window.isSteady() }
    }

    /**
     * Zero point from the window of [DeadLiftSetTracker.ZERO_POINT_WINDOW_MS] ending at sample [end], when the barbell
     * stands still in it. A short window can also catch a steady movement, so the vertical acceleration must be near
     * zero too.
     */
    private fun stillWindowEndingAt(end: Int, fromMs: Long): ZeroPoint? {
        val endMs = samples[end].timeMs
        val startMs = endMs - DeadLiftSetTracker.ZERO_POINT_WINDOW_MS
        if (startMs < fromMs) return null
        var start = end
        while (start > 0 && samples[start - 1].timeMs >= startMs) start--
        val window = samples.subList(start, end + 1)
        if (endMs - window.first().timeMs < DeadLiftSetTracker.ZERO_POINT_WINDOW_MS * MIN_WINDOW_COVERAGE) return null
        if (!window.isSteady()) return null
        if (abs(window.sumOf { it.accelerationY } / window.size) > DeadLiftSetTracker.STILL_ACCELERATION_RANGE) return null
        val velocities = window.map { it.velocity }.sorted()
        return ZeroPoint(velocities[velocities.size / 2], endMs)
    }

    private fun takeZeroPoint(point: ZeroPoint) {
        val current = zeroPoint
        if (current == null || point.atMs > current.atMs) zeroPoint = point
    }

    private fun List<MotionSample>.isSteady(): Boolean =
        listOf(MotionSample::accelerationX, MotionSample::accelerationY, MotionSample::accelerationZ)
            .all { axis -> maxOf(axis) - minOf(axis) <= DeadLiftSetTracker.STILL_ACCELERATION_RANGE }

    private fun correctedMovement(startMs: Long, endMs: Long, movementSamples: List<MotionSample>): CorrectedMovement? {
        if (movementSamples.size < 2) return null
        if (movementSamples.first().timeMs - startMs > DeadLiftSetTracker.DATA_GAP_MS ||
            endMs - movementSamples.last().timeMs > DeadLiftSetTracker.DATA_GAP_MS
        ) {
            return null
        }
        if (dataGaps.any { it.first < endMs && it.last > startMs }) return null
        val startVelocity = velocityAt(startMs)
        val endVelocity = velocityAt(endMs)
        val levelled = unmeasuredSinceMs?.let { it >= endMs } ?: true
        if (levelled && abs(endVelocity - startVelocity) <= DeadLiftSetTracker.MAX_MOVEMENT_DRIFT) {
            return correct(movementSamples, startMs, endMs, startVelocity, endVelocity, approximate = false)
        }
        val before = stillBefore(startMs)?.velocity
        val after = stillAfter(endMs)?.velocity
        return correct(
            movementSamples, startMs, endMs,
            startVelocity = before ?: after ?: startVelocity,
            endVelocity = after ?: before ?: endVelocity,
            approximate = true,
        ).takeIf { it.isPlausible() }
    }

    private fun CorrectedMovement.isPlausible(): Boolean {
        val speeds = velocities.map(::abs)
        return speeds.average() in DeadLiftSetTracker.PLAUSIBLE_MEAN_SPEED &&
            speeds.max() <= DeadLiftSetTracker.MAX_PLAUSIBLE_SPEED
    }

    private fun correct(
        movementSamples: List<MotionSample>,
        startMs: Long,
        endMs: Long,
        startVelocity: Double,
        endVelocity: Double,
        approximate: Boolean,
    ): CorrectedMovement {
        val spanMs = maxOf(endMs - startMs, 1L).toDouble()
        return CorrectedMovement(
            times = LongArray(movementSamples.size) { movementSamples[it].timeMs },
            velocities = DoubleArray(movementSamples.size) { index ->
                val sample = movementSamples[index]
                sample.velocity - (startVelocity + (endVelocity - startVelocity) * (sample.timeMs - startMs) / spanMs)
            },
            approximate = approximate,
        )
    }

    /** Barbell standing still just before a movement starting at [startMs], as reported by the phase detector. */
    private fun stillBefore(startMs: Long): ZeroPoint? {
        val fromMs = maxOf(startMs - DeadLiftSetTracker.STILL_ANCHOR_REACH_MS - DeadLiftSetTracker.ZERO_POINT_WINDOW_MS, zeroPointFloorMs)
        for (end in samples.indices.reversed()) {
            val windowEndMs = samples[end].timeMs
            if (windowEndMs > startMs + DeadLiftSetTracker.ZERO_POINT_LOOKBACK_MS) continue
            if (windowEndMs < startMs - DeadLiftSetTracker.STILL_ANCHOR_REACH_MS) break
            stillWindowEndingAt(end, fromMs)?.let { return it }
        }
        return null
    }

    /** Barbell standing still just after a movement ending at [endMs]; the stop is reported late, so its samples exist. */
    private fun stillAfter(endMs: Long): ZeroPoint? {
        val fromMs = maxOf(endMs - DeadLiftSetTracker.ZERO_POINT_LOOKBACK_MS, zeroPointFloorMs)
        for (end in samples.indices) {
            val windowEndMs = samples[end].timeMs
            if (windowEndMs - DeadLiftSetTracker.ZERO_POINT_WINDOW_MS < fromMs) continue
            if (windowEndMs > endMs + DeadLiftSetTracker.STILL_ANCHOR_REACH_MS + DeadLiftSetTracker.ZERO_POINT_WINDOW_MS) break
            stillWindowEndingAt(end, fromMs)?.let { return it }
        }
        return null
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

    private companion object {
        const val MIN_WINDOW_COVERAGE = 0.8
    }
}
