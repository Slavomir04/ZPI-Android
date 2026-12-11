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

/** Velocity of one movement after drift removal, at the times of the samples taken during it. */
internal class CorrectedMovement(val times: LongArray, val velocities: DoubleArray)

/** Velocity a motion module showed while the barbell stood still, so its live velocity error, at [atMs]. */
internal data class ZeroPoint(val velocity: Double, val atMs: Long)

/**
 * Data of one measuring module during a set: its samples, breaks in its data and the movements whose velocity
 * could be corrected. Drift is removed for every movement between two stops: the velocity is set to 0 at both
 * ends and the difference is removed linearly. The barbell stands still at both ends, so the velocity the module
 * shows there is its real error; a movement whose error exceeds [DeadLiftSetTracker.MAX_MOVEMENT_DRIFT], a movement
 * during a break, or before the module was levelled again after one, stays unmeasured instead of being guessed.
 *
 * The same error is measured live as a [zeroPoint] at every stop in which the barbell stands still for
 * [DeadLiftSetTracker.ZERO_POINT_WINDOW_MS]. Stops are reported late, so a stop is searched from shortly before
 * its start, also when the barbell has already moved on.
 */
internal class MotionTrack(private val startedAtMs: Long) {
    val samples = ArrayList<MotionSample>()
    val movements = mutableListOf<CorrectedMovement>()
    var hasUncorrectedMovement = false
        private set
    var isStill = false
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
    val lastSampleMs: Long? get() = samples.lastOrNull()?.timeMs

    fun add(sample: MotionSample, phaseStartMs: Long, atRest: Boolean) {
        if (sample.timeMs < startedAtMs) return
        val previous = samples.lastOrNull()
        if (previous != null && sample.timeMs < previous.timeMs) return
        if (previous != null && sample.timeMs - previous.timeMs > DeadLiftSetTracker.DATA_GAP_MS) {
            dataGaps += previous.timeMs..sample.timeMs
        }
        samples += sample
        isStill = atRest && stillSince(phaseStartMs)
        if (atRest) stillWindowEndingAt(samples.lastIndex)?.let(::takeZeroPoint)
    }

    fun onPhaseChanged() {
        isStill = false
    }

    fun onRestStarted(restStartMs: Long) {
        restCalibratedAtMs = null
        zeroPointSearchFromMs = maxOf(restStartMs - DeadLiftSetTracker.ZERO_POINT_LOOKBACK_MS, zeroPointFloorMs)
        for (end in samples.indices.reversed()) {
            if (samples[end].timeMs - DeadLiftSetTracker.ZERO_POINT_WINDOW_MS < zeroPointSearchFromMs) break
            val point = stillWindowEndingAt(end) ?: continue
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
        if (corrected == null) hasUncorrectedMovement = true else movements += corrected
        return corrected
    }

    fun samplesIn(range: LongRange): List<MotionSample> = samples.filter { it.timeMs in range }

    /** Corrected velocity at every sample until [endMs], zero outside movements; null if a movement was not measured. */
    fun velocityCurve(endMs: Long): Pair<LongArray, DoubleArray>? {
        if (hasUncorrectedMovement) return null
        val corrected = HashMap<Long, Double>()
        for (movement in movements) movement.times.indices.forEach { corrected[movement.times[it]] = movement.velocities[it] }
        val setSamples = samples.filter { it.timeMs <= endMs }
        return LongArray(setSamples.size) { setSamples[it].timeMs } to
            DoubleArray(setSamples.size) { corrected[setSamples[it].timeMs] ?: 0.0 }
    }

    fun accelerationCurve(endMs: Long): Pair<LongArray, DoubleArray> {
        val setSamples = samples.filter { it.timeMs <= endMs }
        return LongArray(setSamples.size) { setSamples[it].timeMs } to
            DoubleArray(setSamples.size) { setSamples[it].accelerationY }
    }

    private fun stillSince(phaseStartMs: Long): Boolean {
        val nowMs = samples.last().timeMs
        val window = samples.takeLastWhile { it.timeMs >= nowMs - DeadLiftSetTracker.STILL_WINDOW_MS }
        if (window.first().timeMs < phaseStartMs) return false
        if (window.last().timeMs - window.first().timeMs < DeadLiftSetTracker.STILL_WINDOW_MS * MIN_WINDOW_COVERAGE) return false
        return window.isSteady()
    }

    /**
     * Zero point from the window of [DeadLiftSetTracker.ZERO_POINT_WINDOW_MS] ending at sample [end], when the barbell
     * stands still in it. A short window can also catch a steady movement, so the vertical acceleration must be near
     * zero too.
     */
    private fun stillWindowEndingAt(end: Int): ZeroPoint? {
        val endMs = samples[end].timeMs
        val startMs = endMs - DeadLiftSetTracker.ZERO_POINT_WINDOW_MS
        if (startMs < zeroPointSearchFromMs) return null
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
        if (unmeasuredSinceMs?.let { it < endMs } == true) return null
        val startVelocity = velocityAt(startMs)
        val endVelocity = velocityAt(endMs)
        if (abs(endVelocity - startVelocity) > DeadLiftSetTracker.MAX_MOVEMENT_DRIFT) return null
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

    private companion object {
        const val MIN_WINDOW_COVERAGE = 0.8
    }
}
