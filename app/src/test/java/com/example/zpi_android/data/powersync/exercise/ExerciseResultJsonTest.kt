package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.RepSymmetryRecord
import com.example.zpi_android.domain.exercise.SampleRange
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.SymmetryRecord
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TraceRecord
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ExerciseResult da się zapisać do result_json i odczytać bez strat – z konfiguracją JSON taką jak w PowerSyncDataCodec.
 */
class ExerciseResultJsonTest {

    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
        coerceInputValues = false
        allowSpecialFloatingPointValues = false
    }

    private val result = ExerciseResult(
        template = TemplateSnapshot("t", "Wyciskanie", TrackingSettingsStep(symmetryTracking = true), listOf(SetStep(8, 60.0))),
        sideAssignment = SideAssignment("SIM-01", "SIM-02", SideAssignment.Method.SIMULATED_BUTTON),
        simulated = true,
        startedAtEpochMs = 1_000,
        finishedAtEpochMs = 61_000,
        sets = listOf(
            SetRecord(
                setNumber = 1, plannedReps = 8, plannedWeightKg = 60.0, detectedReps = 7, correctedReps = 8,
                startedAtEpochMs = 1_000, durationMs = 40_000, pauses = listOf(PauseRecord(10_000, 2_500)), peakAccelerationMs2 = 5.5f,
                reps = listOf(RepRecord(1, 1_500, 3_500, 5.5f)),
                symmetry = SymmetryRecord("test-peak-ratio-1", true, listOf(RepSymmetryRecord(1, 86, BodySide.RIGHT), RepSymmetryRecord(2, 100, null))),
                trace = TraceRecord(100, left = listOf(0f, 1.5f), right = listOf(0f, 1.2f)),
                sampleRange = SampleRange(1, 2),
            ),
        ),
    )

    @Test
    fun `zapis i odczyt bez strat`() {
        val text = json.encodeToString(ExerciseResult.serializer(), result)
        assertEquals(result, json.decodeFromString(ExerciseResult.serializer(), text))
    }

    @Test
    fun `wynik jest maly - bez surowych probek`() {
        val text = json.encodeToString(ExerciseResult.serializer(), result)
        assertTrue(text.length < 2_000)
        assertTrue(text.contains("\"correctedReps\":8") && text.contains("\"detectedReps\":7"))
    }
}
