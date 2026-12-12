package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.modules.tilt.IBarbelTiltCenter
import kotlin.math.abs

/**
 * Tilt of the barbell measured by one module during a set, see [IBarbelTiltCenter], stamped with the epoch ms of
 * reception.
 */
internal class TiltTrack {
    private val times = ArrayList<Long>()
    private val values = ArrayList<Double>()
    private val dataGaps = mutableListOf<LongRange>()

    val latest: Double? get() = values.lastOrNull()

    fun add(timeMs: Long, degrees: Double) {
        val previousMs = times.lastOrNull()
        if (previousMs != null && timeMs < previousMs) return
        if (previousMs != null && timeMs - previousMs > DeadLiftSetTracker.DATA_GAP_MS) dataGaps += previousMs..timeMs
        times += timeMs
        values += degrees
    }

    /** Median tilt in [range], where the barbell lies still; null with fewer than [MIN_LEVEL_SAMPLES] samples. */
    fun levelIn(range: LongRange): Double? {
        val tilts = indicesIn(range).map { values[it] }.sorted()
        return if (tilts.size < MIN_LEVEL_SAMPLES) null else tilts[tilts.size / 2]
    }

    /** Tilt in [range] farthest from [level], as the difference from it; null without samples or across a break in data. */
    fun largestDeviationIn(range: LongRange, level: Double): Double? {
        if (dataGaps.any { it.first < range.last && it.last > range.first }) return null
        return indicesIn(range).map { values[it] - level }.maxByOrNull { abs(it) }
    }

    private fun indicesIn(range: LongRange): IntRange = firstAtOrAfter(range.first) until firstAtOrAfter(range.last + 1)

    private fun firstAtOrAfter(timeMs: Long): Int {
        var low = 0
        var high = times.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (times[middle] < timeMs) low = middle + 1 else high = middle
        }
        return low
    }

    companion object {
        /** About 100 ms of tilt states of one module, which [IModuleService] updates 60 times a second. */
        const val MIN_LEVEL_SAMPLES = 6
    }
}
