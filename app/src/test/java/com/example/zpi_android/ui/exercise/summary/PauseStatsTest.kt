package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.SetRecord
import org.junit.Assert.assertEquals
import org.junit.Test

class PauseStatsTest {

    @Test
    fun numbersEachPauseByTheRepetitionBeforeItAndLeavesAGapWhereNoneWasRecorded() {
        val reps = (1..5).map { rep(number = it, startOffsetMs = 1_000L + (it - 1) * 6_000L) }
        val pauses = listOf(PauseRecord(3_500, 3_500), PauseRecord(15_500, 4_800), PauseRecord(21_500, 3_500))
        val record = set(pauses = pauses, reps = reps)

        assertEquals(
            listOf(
                PauseBar(1, 3_500, deviationMs = -500),
                PauseBar(2, durationMs = null, deviationMs = null),
                PauseBar(3, 4_800, deviationMs = 800),
                PauseBar(4, 3_500, deviationMs = -500),
            ),
            record.pauseBars(plannedMs = 4_000),
        )
    }

    @Test
    fun numbersPausesInTimeOrderWithoutRepetitions() {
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
    fun noBarsWithoutRecordedPauses() {
        val reps = (1..3).map { rep(number = it, startOffsetMs = it * 5_000L) }

        assertEquals(emptyList<PauseBar>(), set(pauses = null).pauseBars(plannedMs = 4_000))
        assertEquals(emptyList<PauseBar>(), set(pauses = emptyList(), reps = reps).pauseBars(plannedMs = 4_000))
    }

    private fun rep(number: Int, startOffsetMs: Long) =
        RepRecord(number = number, startOffsetMs = startOffsetMs, endOffsetMs = startOffsetMs + 2_500, peakAccelerationMs2 = 3f)

    private fun set(pauses: List<PauseRecord>?, reps: List<RepRecord> = emptyList()) =
        SetRecord(setNumber = 1, startedAtEpochMs = 0, durationMs = 60_000, pauses = pauses, reps = reps)
}
