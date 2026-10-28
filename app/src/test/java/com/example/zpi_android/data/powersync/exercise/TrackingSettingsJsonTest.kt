package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Zgodność `sequence_json` z polem symetrii – na prawdziwym koderze repozytorium (PowerSyncDataCodec).
 * Ten sam pakiet co koder, bo jest `internal`.
 */
class TrackingSettingsJsonTest {

    private val codec = PowerSyncDataCodec()

    @Test
    fun `stary szablon bez pola symetrii wczytuje sie z symetria wylaczona`() {
        val old = """[{"type":"TrackingSettings","movementDynamics":true,"repCounting":false},{"type":"Set","reps":8,"weightKg":60.0}]"""
        val settings = codec.jsonToExerciseSteps(old).filterIsInstance<TrackingSettingsStep>().single()
        assertFalse(settings.symmetryTracking)
    }

    @Test
    fun `symetria zapisuje sie i wraca bez zmian`() {
        val steps = listOf(TrackingSettingsStep(repCounting = false, symmetryTracking = true), SetStep(5, 100.0))
        val json = codec.exerciseStepsToJson(steps)
        assertTrue(json.contains("\"symmetryTracking\":true"))
        assertEquals(steps, codec.jsonToExerciseSteps(json))
    }

    @Test
    fun `bez symetrii pole nie jest zapisywane`() {
        // Klienci bez pola symetrii (ignoreUnknownKeys = false) nadal czytają takie szablony.
        assertFalse(codec.exerciseStepsToJson(listOf(TrackingSettingsStep())).contains("symmetryTracking"))
    }
}
