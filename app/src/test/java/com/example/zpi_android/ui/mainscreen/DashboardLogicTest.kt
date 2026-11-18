package com.example.zpi_android.ui.mainscreen

import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.ui.history.HistoryEntry
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalTime::class)
class DashboardLogicTest {

    private val zone = ZoneId.of("Europe/Warsaw")
    private val today = LocalDate.of(2026, 10, 27)
    private fun at(date: LocalDate) = date.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()

    private fun template(id: String, owner: String?, createdAt: Long, symmetry: Boolean = false) = ExerciseTemplate(
        id = id, userId = owner, name = id,
        sequenceJson = TrainingPlan(listOf(SetStep(8, 60.0)), TrackingSettingsStep(symmetryTracking = symmetry)).toSequence(),
        createdAt = Instant.fromEpochMilliseconds(createdAt),
    )

    private fun entry(id: String, templateId: String, date: LocalDate, sets: Int = 1, simulated: Boolean = false) = HistoryEntry(
        exerciseId = id, name = templateId, templateId = templateId, startedAtEpochMs = at(date), status = Exercise.Status.FINISHED,
        result = ExerciseResult(
            template = TemplateSnapshot(templateId, templateId, TrackingSettingsStep(), listOf(SetStep(8, 60.0))),
            simulated = simulated,
            startedAtEpochMs = at(date),
            sets = List(sets) { SetRecord(it + 1, plannedReps = 8, plannedWeightKg = 60.0, detectedReps = 8, startedAtEpochMs = 0, durationMs = 1_000) },
        ),
    )

    @Test
    fun weekFromMondayCountsTrainingsSetsAndVolume() {
        val entries = listOf(
            entry("mon", "a", LocalDate.of(2026, 10, 26), sets = 2),
            entry("tue", "a", today, sets = 1, simulated = true),
            entry("sun", "a", LocalDate.of(2026, 10, 25), sets = 5),
        )
        val week = weekSummary(entries, at(today), zone)
        assertEquals(2, week.trainings)
        assertEquals(3, week.sets)
        assertEquals(1440.0, week.volumeKg!!, 0.0)
        assertTrue(week.includesSimulated)
        assertNull(weekSummary(emptyList(), at(today), zone).volumeKg)
    }

    @Test
    fun quickStartHasOwnTemplatesWithRecentlyUsedFirst() {
        val templates = listOf(
            template("old", "me", createdAt = 1),
            template("used", "me", createdAt = 2, symmetry = true),
            template("newest", "me", createdAt = 3),
            template("shared", null, createdAt = 4),
            template("foreign", "other", createdAt = 5),
        )
        val entries = listOf(
            entry("e1", "used", today.minusDays(3)),
            entry("e2", "old", today.minusDays(10)),
        )
        val items = quickStartTemplates(templates, entries, userId = "me")
        assertEquals(listOf("used", "old", "newest"), items.map { it.template.id })
        assertTrue(items.first().requiresSetup)
        assertFalse(items.last().requiresSetup)
        assertTrue(quickStartTemplates(templates, entries, userId = null).isEmpty())
    }
}
