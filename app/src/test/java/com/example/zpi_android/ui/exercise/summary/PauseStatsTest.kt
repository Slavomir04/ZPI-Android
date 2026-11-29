package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.SetRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PauseStatsTest {

    @Test
    fun numbersPausesByTheRepetitionTheyFollowInTimeOrder() {
        val record = set(pauses = listOf(PauseRecord(9_000, 800), PauseRecord(3_000, 1_200)))

        assertEquals(
            listOf(PauseBar(1, 1_200, exceeded = true), PauseBar(2, 800, exceeded = false)),
            record.pauseBars(thresholdMs = 1_000),
        )
    }

    @Test
    fun aPauseOfExactlyTheThresholdExceedsIt() {
        val record = set(pauses = listOf(PauseRecord(3_000, 1_000)))

        assertTrue(record.pauseBars(thresholdMs = 1_000).single().exceeded)
    }

    @Test
    fun noBarsWithoutPauseTracking() {
        assertEquals(emptyList<PauseBar>(), set(pauses = null).pauseBars(thresholdMs = 1_000))
    }

    private fun set(pauses: List<PauseRecord>?) = SetRecord(setNumber = 1, startedAtEpochMs = 0, durationMs = 20_000, pauses = pauses)
}
