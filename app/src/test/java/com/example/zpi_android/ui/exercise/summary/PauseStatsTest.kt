package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.SetRecord
import org.junit.Assert.assertEquals
import org.junit.Test

class PauseStatsTest {

    @Test
    fun numbersPausesByTheRepetitionTheyFollowInTimeOrder() {
        val record = set(pauses = listOf(PauseRecord(9_000, 3_200), PauseRecord(3_000, 5_100)))

        assertEquals(
            listOf(PauseBar(1, 5_100, deviationMs = 1_100), PauseBar(2, 3_200, deviationMs = -800)),
            record.pauseBars(plannedMs = 4_000),
        )
    }

    @Test
    fun marksPausesByHowFarTheyWereFromThePlanInEitherDirection() {
        val durations = listOf(4_600L, 3_000L, 5_900L, 6_000L, 1_500L)
        val record = set(pauses = durations.mapIndexed { index, duration -> PauseRecord(index * 10_000L, duration) })

        assertEquals(
            listOf(PauseDeviation.CLOSE, PauseDeviation.NOTICEABLE, PauseDeviation.NOTICEABLE, PauseDeviation.LARGE, PauseDeviation.LARGE),
            record.pauseBars(plannedMs = 4_000).map { it.deviation },
        )
    }

    @Test
    fun noBarsWithoutPauseTracking() {
        assertEquals(emptyList<PauseBar>(), set(pauses = null).pauseBars(plannedMs = 4_000))
    }

    private fun set(pauses: List<PauseRecord>?) = SetRecord(setNumber = 1, startedAtEpochMs = 0, durationMs = 60_000, pauses = pauses)
}
