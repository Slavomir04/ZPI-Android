package com.example.zpi_android.history

import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.ui.mainscreen.quickStartTemplates
import com.example.zpi_android.ui.mainscreen.weekSummary
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ekran Start: tydzień w liczbach i szablony do szybkiego startu. */
@OptIn(ExperimentalTime::class)
class DashboardLogicTest {

    private val zone = ZoneId.of("Europe/Warsaw")
    private val today = LocalDate.of(2026, 10, 27) // wtorek
    private fun at(date: LocalDate) = date.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()

    private fun template(id: String, owner: String?, createdAt: Long, symmetry: Boolean = false) = ExerciseTemplate(
        id = id, userId = owner, name = id,
        sequenceJson = TrainingPlan(listOf(SetStep(8, 60.0)), TrackingSettingsStep(symmetryTracking = symmetry)).toSequence(),
        createdAt = Instant.fromEpochMilliseconds(createdAt),
    )

    private fun entry(id: String, templateId: String, date: LocalDate, sets: Int = 1, generated: Boolean = false) = HistoryEntry(
        exerciseId = id, name = templateId, templateId = templateId, startedAtEpochMs = at(date), status = Exercise.Status.FINISHED,
        result = ExerciseResult(
            template = TemplateSnapshot(templateId, templateId, TrackingSettingsStep(), listOf(SetStep(8, 60.0))),
            startedAtEpochMs = at(date),
            sets = List(sets) { SetRecord(it + 1, plannedReps = 8, plannedWeightKg = 60.0, detectedReps = 8, startedAtEpochMs = 0, durationMs = 1_000) },
        ),
        isGenerated = generated,
    )

    @Test
    fun `tydzien od poniedzialku liczy treningi, serie i ciezar`() {
        val entries = listOf(
            entry("mon", "a", LocalDate.of(2026, 10, 26), sets = 2),
            entry("tue", "a", today, sets = 1, generated = true),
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
    fun `szybki start - wlasne szablony, ostatnio uzywane na gorze, bez danych z generatora`() {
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
            // Generator ma własne, wymyślone id – ale gdyby trafił na prawdziwe, nie zmienia kolejności.
            entry("g", "newest", today.minusDays(1), generated = true),
        )
        val items = quickStartTemplates(templates, entries, userId = "me")
        assertEquals(listOf("used", "old", "newest"), items.map { it.template.id })
        assertTrue(items.first().requiresSetup)
        assertFalse(items.last().requiresSetup)
        assertTrue(quickStartTemplates(templates, entries, userId = null).isEmpty())
    }
}
