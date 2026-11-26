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
        val set = set(1, rep(1, 0.5, 0.8), rep(2, null, null), rep(3, 0.4, 0.9))

        assertEquals(0.45, set.meanConcentricVelocity!!, 1e-9)
        assertEquals(0.9, set.peakConcentricVelocity!!, 1e-9)
        assertEquals(2, set.measuredVelocityReps)
    }

    @Test
    fun setWithoutMeasuredVelocityHasNoStatistics() {
        val set = set(1, rep(1, null, null))

        assertNull(set.meanConcentricVelocity)
        assertNull(set.peakConcentricVelocity)
    }

    @Test
    fun exerciseStatisticsWeighEveryRepetitionEqually() {
        val result = ExerciseResult(
            template = TemplateSnapshot("t", "Martwy ciąg", TrackingSettingsStep(), emptyList()),
            startedAtEpochMs = 0,
            sets = listOf(
                set(1, rep(1, 0.6, 0.8), rep(2, 0.6, 0.85), rep(3, 0.6, 0.9)),
                set(2, rep(1, 0.2, 1.1)),
            ),
        )

        assertEquals(0.5, result.meanConcentricVelocity!!, 1e-9)
        assertEquals(1.1, result.peakConcentricVelocity!!, 1e-9)
    }

    private fun rep(number: Int, mean: Double?, peak: Double?) = RepRecord(
        number = number,
        startOffsetMs = number * 3_000L,
        endOffsetMs = number * 3_000L + 2_000,
        peakAccelerationMs2 = 3f,
        meanConcentricVelocityMetersPerSecond = mean,
        peakConcentricVelocityMetersPerSecond = peak,
    )

    private fun set(number: Int, vararg reps: RepRecord) = SetRecord(
        setNumber = number,
        startedAtEpochMs = 0,
        durationMs = 30_000,
        reps = reps.toList(),
    )
}
