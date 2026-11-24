package com.example.zpi_android.domain.exercise_data.charts

import com.example.zpi_android.domain.exercise.ChartKeys
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartSimplifierTest {

    @Test
    fun shouldKeepOnlyEndsOfStraightLines() {
        val times = LongArray(300) { it * 10L }
        val flat = FloatArray(300) { 0.5f }
        val ramp = FloatArray(300) { it * 0.01f }

        assertEquals(listOf(0, 299), ChartSimplifier.keepIndices(times, listOf(flat), listOf(0.01f)).toList())
        assertEquals(listOf(0, 299), ChartSimplifier.keepIndices(times, listOf(ramp), listOf(0.01f)).toList())
    }

    @Test
    fun shouldStayWithinEpsilonAndKeepThePeak() {
        val times = LongArray(2_000) { it * 10L }
        val values = FloatArray(2_000) { i -> if (i < 800) 0f else (sin((i - 800) / 40.0) * 1.2).toFloat() }
        val epsilon = 0.02f

        val kept = ChartSimplifier.keepIndices(times, listOf(values), listOf(epsilon))

        assertTrue("kept ${kept.size}", kept.size < 400)
        assertTrue(maxError(times, values, kept) <= epsilon + 1e-6)
        assertTrue(kept.count { it < 800 } <= 2)
        val peak = values.max()
        assertTrue(kept.any { abs(values[it] - peak) < epsilon })
    }

    @Test
    fun shouldGrowEpsilonInsteadOfExceedingPointLimit() {
        val times = LongArray(5_000) { it * 10L }
        val noisy = FloatArray(5_000) { i -> if (i % 2 == 0) 1f else -1f }

        val kept = ChartSimplifier.simplify(times, listOf(noisy), listOf(0.01f), maxPoints = 300)

        assertTrue(kept.size <= 300)
        assertEquals(0, kept.first())
        assertEquals(4_999, kept.last())
    }

    @Test
    fun shouldSimplifySeriesTogetherOnSharedTimes() {
        val times = LongArray(1_000) { it * 10L }
        val left = FloatArray(1_000) { i -> if (i in 200..260) 3f else 0f }
        val right = FloatArray(1_000) { i -> if (i in 600..640) 2f else 0f }

        val chart = ChartSimplifier.chart(times, mapOf(ChartKeys.LEFT to left, ChartKeys.RIGHT to right), epsilon = 0.1f)

        assertTrue(chart.isDrawable)
        assertEquals(listOf(ChartKeys.LEFT, ChartKeys.RIGHT), chart.series.map { it.key })
        val kept = chart.timesMs.map { t -> times.indexOfFirst { it == t.toLong() } }.toIntArray()
        assertTrue(maxError(times, left, kept) <= 0.1 + 1e-6)
        assertTrue(maxError(times, right, kept) <= 0.1 + 1e-6)
    }

    private fun maxError(times: LongArray, values: FloatArray, kept: IntArray): Double =
        times.indices.maxOf { abs(interpolate(times, values, kept, times[it]) - values[it]) }

    private fun interpolate(times: LongArray, values: FloatArray, kept: IntArray, t: Long): Double {
        val next = kept.indexOfFirst { times[it] >= t }.coerceAtLeast(1)
        val a = kept[next - 1]
        val b = kept[next]
        val fraction = if (times[b] == times[a]) 0.0 else (t - times[a]).toDouble() / (times[b] - times[a])
        return values[a] + (values[b] - values[a]) * fraction
    }
}
