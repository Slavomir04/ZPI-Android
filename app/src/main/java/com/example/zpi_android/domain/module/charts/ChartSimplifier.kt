package com.example.zpi_android.domain.module.charts

import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartValues
import kotlin.math.abs
import kotlin.math.max

/**
 * Ramer–Douglas–Peucker simplification of chart series: keeps only the points needed to draw the shape,
 * so a polyline through the kept points never differs from the original by more than epsilon.
 * The error is measured vertically (in value units), because time and value axes have different units.
 * Several series on one time axis are simplified together, so they keep shared point times.
 */
object ChartSimplifier {
    const val VELOCITY_EPSILON = 0.02f
    const val ACCELERATION_EPSILON = 0.15f
    const val MAX_POINTS = 600

    /**
     * @param timesMs point times, ascending
     * @param series values per key, each the same length as [timesMs]
     * @param epsilon allowed error, in the units of the series
     * @return simplified chart with at most [maxPoints] points
     */
    fun chart(timesMs: LongArray, series: Map<String, FloatArray>, epsilon: Float, maxPoints: Int = MAX_POINTS): ChartData {
        val keys = series.keys.toList()
        val kept = simplify(timesMs, keys.map { series.getValue(it) }, keys.map { epsilon }, maxPoints)
        return ChartData(
            timesMs = kept.map { timesMs[it].toInt() },
            series = keys.map { key -> ChartValues(key, series.getValue(key).let { values -> kept.map { values[it] } }) },
        )
    }

    /** Indices of kept points, ascending, always including the first and the last one. */
    fun keepIndices(times: LongArray, series: List<FloatArray>, epsilons: List<Float>): IntArray {
        require(series.isNotEmpty() && series.size == epsilons.size) { "Every series needs its epsilon" }
        require(series.all { it.size == times.size }) { "Series must have the length of the time axis" }
        require(epsilons.all { it > 0f }) { "Epsilon must be positive" }
        val n = times.size
        if (n <= 2) return IntArray(n) { it }

        val keep = BooleanArray(n)
        keep[0] = true
        keep[n - 1] = true
        val ranges = ArrayDeque<Pair<Int, Int>>()
        ranges.addLast(0 to n - 1)
        while (ranges.isNotEmpty()) {
            val (start, end) = ranges.removeLast()
            if (end - start < 2) continue
            var worstIndex = -1
            var worstRatio = 1.0
            val t0 = times[start].toDouble()
            val span = (times[end] - times[start]).toDouble()
            for (i in start + 1 until end) {
                val fraction = if (span <= 0.0) 0.0 else (times[i] - t0) / span
                for (s in series.indices) {
                    val values = series[s]
                    val expected = values[start] + (values[end] - values[start]) * fraction
                    val ratio = abs(values[i] - expected) / epsilons[s]
                    if (ratio > worstRatio) {
                        worstRatio = ratio
                        worstIndex = i
                    }
                }
            }
            if (worstIndex >= 0) {
                keep[worstIndex] = true
                ranges.addLast(start to worstIndex)
                ranges.addLast(worstIndex to end)
            }
        }
        return keep.indices.filter { keep[it] }.toIntArray()
    }

    /** Like [keepIndices], but grows epsilon until at most [maxPoints] points are kept. */
    fun simplify(times: LongArray, series: List<FloatArray>, epsilons: List<Float>, maxPoints: Int): IntArray {
        require(maxPoints >= 2) { "A chart needs at least 2 points" }
        var scale = 1f
        var kept = keepIndices(times, series, epsilons)
        var rounds = 0
        while (kept.size > maxPoints && rounds < MAX_ROUNDS) {
            scale *= EPSILON_GROWTH
            kept = keepIndices(times, series, epsilons.map { it * scale })
            rounds++
        }
        if (kept.size <= maxPoints) return kept
        val step = max(1.0, (kept.size - 1).toDouble() / (maxPoints - 1))
        return IntArray(maxPoints) { i -> kept[minOf(kept.size - 1, Math.round(i * step).toInt())] }.distinct().toIntArray()
    }

    private const val EPSILON_GROWTH = 1.5f
    private const val MAX_ROUNDS = 20
}
