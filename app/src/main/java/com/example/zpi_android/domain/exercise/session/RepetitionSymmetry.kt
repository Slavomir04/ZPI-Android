package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.exercise.BodySide
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Experimental symmetry of one pull, from the upward velocity of the left and right end of the barbell measured
 * by two modules. The velocity profiles are compared at every sample of both modules, so an end that lags in the
 * middle of the pull lowers the result even when both ends reach the top together. 100% means both ends rose at
 * the same speed the whole time; profiles that differ only in scale give 100 · (1 − |L − R| / max(L, R)).
 */
data class RepetitionSymmetry(
    val percent: Int,
    /** Side whose end rose faster; null when both rose equally. */
    val dominantSide: BodySide?,
) {
    companion object {
        const val ALGORITHM_VERSION = "pull-velocity-profile-v1"
        internal const val MIN_SAMPLES = 3

        /** Velocities are corrected for drift and only their upward part counts; null without enough upward movement. */
        internal fun of(left: TimedVelocities, right: TimedVelocities): RepetitionSymmetry? {
            if (listOf(left, right).any { side -> side.size < MIN_SAMPLES || side.velocities.none { it > 0.0 } }) return null
            var difference = 0.0
            var scale = 0.0
            var balance = 0.0
            fun compare(leftVelocity: Double, rightVelocity: Double) {
                val l = maxOf(leftVelocity, 0.0)
                val r = maxOf(rightVelocity, 0.0)
                difference += abs(l - r)
                scale += maxOf(l, r)
                balance += l - r
            }
            left.times.indices.forEach { compare(left.velocities[it], right.at(left.times[it])) }
            right.times.indices.forEach { compare(left.at(right.times[it]), right.velocities[it]) }
            if (scale <= 0.0) return null
            val percent = (100 * (1 - difference / scale)).roundToInt().coerceIn(0, 100)
            val dominant = when {
                percent == 100 -> null
                balance > 0 -> BodySide.LEFT
                balance < 0 -> BodySide.RIGHT
                else -> null
            }
            return RepetitionSymmetry(percent, dominant)
        }
    }
}

/** Velocity samples of one module in time order. */
internal class TimedVelocities(val times: List<Long>, val velocities: List<Double>) {
    val size: Int get() = times.size

    /** Velocity at [timeMs] by linear interpolation; outside the samples the nearest one. */
    fun at(timeMs: Long): Double {
        val after = times.indexOfFirst { it >= timeMs }
        if (after == -1) return velocities.last()
        if (after == 0 || times[after] == timeMs) return velocities[after]
        val fraction = (timeMs - times[after - 1]).toDouble() / (times[after] - times[after - 1])
        return velocities[after - 1] + (velocities[after] - velocities[after - 1]) * fraction
    }
}
