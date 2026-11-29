package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.ChartRange
import com.example.zpi_android.domain.exercise.ChartValues
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VelocityStatsTest {

    @Test
    fun setStatisticsUseOnlyMeasuredRepetitions() {
        val set = set(1, rep(1, up = 0.5, upPeak = 0.8), rep(2), rep(3, up = 0.4, upPeak = 0.9))

        val up = set.velocityStats(LiftDirection.UP)
        assertEquals(0.45, up.mean!!, 1e-9)
        assertEquals(0.9, up.peak!!, 1e-9)
        assertEquals(2, up.measuredReps)
    }

    @Test
    fun keepsBothDirectionsApart() {
        val set = set(1, rep(1, up = 0.5, upPeak = 0.8, down = 0.3, downPeak = 0.6), rep(2, down = 0.5, downPeak = 0.7))

        val down = set.velocityStats(LiftDirection.DOWN)
        assertEquals(0.4, down.mean!!, 1e-9)
        assertEquals(0.7, down.peak!!, 1e-9)
        assertEquals(2, down.measuredReps)
        assertEquals(1, set.velocityStats(LiftDirection.UP).measuredReps)
    }

    @Test
    fun setWithoutMeasuredVelocityHasNoStatistics() {
        val stats = set(1, rep(1)).velocityStats(LiftDirection.UP)

        assertNull(stats.mean)
        assertNull(stats.peak)
        assertEquals(0, stats.measuredReps)
    }

    @Test
    fun exerciseStatisticsWeighEveryRepetitionEqually() {
        val result = ExerciseResult(
            template = TemplateSnapshot("t", "Martwy ciąg", TrackingSettingsStep(), emptyList()),
            startedAtEpochMs = 0,
            sets = listOf(
                set(1, rep(1, up = 0.6, upPeak = 0.8), rep(2, up = 0.6, upPeak = 0.85), rep(3, up = 0.6, upPeak = 0.9)),
                set(2, rep(1, up = 0.2, upPeak = 1.1)),
            ),
        )

        val up = result.velocityStats(LiftDirection.UP)
        assertEquals(0.5, up.mean!!, 1e-9)
        assertEquals(1.1, up.peak!!, 1e-9)
        assertNull(result.velocityStats(LiftDirection.DOWN).mean)
    }

    @Test
    fun countsApproximateRepetitionsAmongTheMeasuredOnes() {
        val set = set(
            1,
            rep(1, up = 0.5, upPeak = 0.8, upApproximate = true),
            rep(2, up = 0.4, upPeak = 0.7, down = 0.3, downPeak = 0.5, downApproximate = true),
            rep(3, up = 0.6, upPeak = 0.9),
        )

        val up = set.velocityStats(LiftDirection.UP)
        assertEquals(3, up.measuredReps)
        assertEquals(1, up.approximateReps)
        assertEquals("z 3 powtórzeń · przybliżone: 1", up.repsNote)
        assertEquals("z 1 powtórzenia · przybliżone: 1", set.velocityStats(LiftDirection.DOWN).repsNote)
        assertEquals("z 3 powtórzeń", set(2, rep(1, up = 0.5, upPeak = 0.8), rep(2, up = 0.4, upPeak = 0.7), rep(3, up = 0.6, upPeak = 0.9))
            .velocityStats(LiftDirection.UP).repsNote)
    }

    @Test
    fun namesTheRepetitionsWithApproximateVelocity() {
        val reps = listOf(
            rep(1, up = 0.5, upApproximate = true),
            rep(2, up = 0.4, down = 0.3, downApproximate = true),
            rep(3, up = 0.6, upApproximate = true),
            rep(4, upApproximate = true),
        )

        assertEquals("w górę: 1, 3 · w dół: 2", reps.approximateVelocityReps())
        assertNull(listOf(rep(1, up = 0.5)).approximateVelocityReps())
    }

    @Test
    fun drawsARangeFromThePointsAroundIt() {
        val chart = ChartData(listOf(0, 500, 1_200, 1_400, 2_000, 3_000), listOf(ChartValues(ChartKeys.VELOCITY, List(6) { 0f })))

        assertEquals(1..4, chart.pointsCovering(ChartRange(1_000, 1_800)))
        assertEquals(2..3, chart.pointsCovering(ChartRange(1_200, 1_400)))
        assertEquals(0..1, chart.pointsCovering(ChartRange(-100, 300)))
        assertEquals(4..5, chart.pointsCovering(ChartRange(2_500, 3_600)))
    }

    private fun rep(
        number: Int,
        up: Double? = null,
        upPeak: Double? = null,
        down: Double? = null,
        downPeak: Double? = null,
        upApproximate: Boolean = false,
        downApproximate: Boolean = false,
    ) = RepRecord(
        number = number,
        startOffsetMs = number * 3_000L,
        endOffsetMs = number * 3_000L + 2_000,
        peakAccelerationMs2 = 3f,
        meanConcentricVelocityMetersPerSecond = up,
        peakConcentricVelocityMetersPerSecond = upPeak,
        meanEccentricVelocityMetersPerSecond = down,
        peakEccentricVelocityMetersPerSecond = downPeak,
        concentricVelocityApproximate = upApproximate,
        eccentricVelocityApproximate = downApproximate,
    )

    private fun set(number: Int, vararg reps: RepRecord) = SetRecord(
        setNumber = number,
        startedAtEpochMs = 0,
        durationMs = 30_000,
        reps = reps.toList(),
    )
}
