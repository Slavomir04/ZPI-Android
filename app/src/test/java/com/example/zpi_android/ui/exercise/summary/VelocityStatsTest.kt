package com.example.zpi_android.ui.exercise.summary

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

    private fun rep(number: Int, up: Double? = null, upPeak: Double? = null, down: Double? = null, downPeak: Double? = null) = RepRecord(
        number = number,
        startOffsetMs = number * 3_000L,
        endOffsetMs = number * 3_000L + 2_000,
        peakAccelerationMs2 = 3f,
        meanConcentricVelocityMetersPerSecond = up,
        peakConcentricVelocityMetersPerSecond = upPeak,
        meanEccentricVelocityMetersPerSecond = down,
        peakEccentricVelocityMetersPerSecond = downPeak,
    )

    private fun set(number: Int, vararg reps: RepRecord) = SetRecord(
        setNumber = number,
        startedAtEpochMs = 0,
        durationMs = 30_000,
        reps = reps.toList(),
    )
}
