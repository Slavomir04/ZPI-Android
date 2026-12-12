package com.example.zpi_android.data.powersync.template

import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import org.junit.Assert.assertEquals
import org.junit.Test

class PowerSyncTemplateStepsCompatibilityTest {
    @Test
    fun shouldUseDefaultPreparationForTemplatesSavedBeforeTheFieldsExisted() {
        val stored = """
            [
                {"type": "TrackingSettings", "pauseTracking": true, "pauseThresholdMillis": 3000},
                {"type": "Set", "reps": 8, "weightKg": 60.0}
            ]
        """.trimIndent()

        val settings = ExerciseTemplateCodec.decode(stored).first() as TrackingSettingsStep

        assertEquals(0, settings.prepCountdownSeconds)
        assertEquals(true, settings.preparationSounds)
        assertEquals(true, settings.pauseTracking)
        assertEquals(3000, settings.pauseThresholdMillis)
    }

    @Test
    fun shouldKeepChosenPreparationAfterSaving() {
        val steps = listOf(TrackingSettingsStep(prepCountdownSeconds = 10, preparationSounds = false), SetStep(5, 100.0))

        assertEquals(steps, ExerciseTemplateCodec.decode(ExerciseTemplateCodec.encode(steps)))
    }

    @Test
    fun shouldIgnoreFieldsAddedByNewerAppVersions() {
        val storedSteps = """[{"type": "TrackingSettings", "prepCountdownSeconds": 5, "addedLater": 1}]"""
        assertEquals(
            listOf(TrackingSettingsStep(prepCountdownSeconds = 5)),
            ExerciseTemplateCodec.decode(storedSteps),
        )
    }
}
