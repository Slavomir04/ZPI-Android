package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import org.junit.Assert.assertEquals
import org.junit.Test

class PowerSyncTemplateStepsCompatibilityTest {
    private val codec = PowerSyncDataCodec()

    @Test
    fun shouldUseDefaultPreparationForTemplatesSavedBeforeTheFieldsExisted() {
        val stored = """
            [
                {"type": "TrackingSettings", "pauseTracking": true, "pauseThresholdMillis": 3000},
                {"type": "Set", "reps": 8, "weightKg": 60.0}
            ]
        """.trimIndent()

        val settings = codec.jsonToExerciseSteps(stored).first() as TrackingSettingsStep

        assertEquals(0, settings.prepCountdownSeconds)
        assertEquals(true, settings.preparationSounds)
        assertEquals(true, settings.pauseTracking)
        assertEquals(3000, settings.pauseThresholdMillis)
    }

    @Test
    fun shouldKeepChosenPreparationAfterSaving() {
        val steps = listOf(TrackingSettingsStep(prepCountdownSeconds = 10, preparationSounds = false), SetStep(5, 100.0))

        assertEquals(steps, codec.jsonToExerciseSteps(codec.exerciseStepsToJson(steps)))
    }

    @Test
    fun shouldIgnoreFieldsAddedByNewerAppVersions() {
        val storedSteps = """[{"type": "TrackingSettings", "prepCountdownSeconds": 5, "addedLater": 1}]"""
        val storedResult = """
            {
                "template": {"templateId": "t", "name": "Squat", "settings": {}, "plannedSets": [], "addedLater": "x"},
                "startedAtEpochMs": 1000,
                "addedLater": [1, 2]
            }
        """.trimIndent()

        assertEquals(listOf(TrackingSettingsStep(prepCountdownSeconds = 5)), codec.jsonToExerciseSteps(storedSteps))
        assertEquals(
            ExerciseResult(template = TemplateSnapshot("t", "Squat", TrackingSettingsStep(), emptyList()), startedAtEpochMs = 1_000),
            codec.jsonToExerciseResult(storedResult),
        )
    }
}
