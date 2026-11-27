package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.data.powersync.uploadPayload
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

class PowerSyncExerciseResultTest {
    private val timestamp = Instant.fromEpochMilliseconds(1_700_000_000_000)
    private val template = ExerciseTemplate(
        id = "template",
        name = "Squat",
        sequenceJson = listOf(TrackingSettingsStep(), SetStep(10, 20.0)),
        createdAt = timestamp,
    )

    @Test
    fun shouldPreserveNestedResultThroughUploadAndDomainMapping() {
        val expected = ExerciseResult(
            template = TemplateSnapshot(
                templateId = template.id,
                name = template.name,
                settings = TrackingSettingsStep(pauseTracking = true, symmetryTracking = true),
                plannedSets = listOf(SetStep(10, 20.0)),
            ),
            sideAssignment = SideAssignment("left", "right", SideAssignment.Method.MANUAL),
            simulated = true,
            startedAtEpochMs = 1_000,
            finishedAtEpochMs = 6_000,
            sets = listOf(SetRecord(
                setNumber = 1,
                plannedReps = 10,
                plannedWeightKg = 20.0,
                detectedReps = 9,
                correctedReps = 10,
                correctedWeightKg = 22.5,
                startedAtEpochMs = 1_000,
                durationMs = 5_000,
                pauses = listOf(PauseRecord(2_000, 500)),
                peakAccelerationMs2 = 3.5f,
                reps = listOf(RepRecord(1, 0, 1_000, 3.5f)),
                symmetry = SymmetryRecord("v1", true, listOf(RepSymmetryRecord(1, 95, BodySide.LEFT))),
                trace = TraceRecord(100, left = listOf(1f), right = listOf(2f), combined = listOf(3f)),
                sampleRange = SampleRange(1_000_000, 6_000_000),
            )),
        )
        val stored = ExerciseResultCodec.encode(expected)
        val payload = uploadPayload(ExerciseEntity, buildJsonObject { put("result", stored) })

        assertEquals(Json.encodeToJsonElement(expected), payload["result"])
        val downloaded = payload.getValue("result").toString()
        assertEquals(expected, entity(downloaded).toDomain().result)
    }

    @Test
    fun shouldDecodeResultWithOmittedOptionalFields() {
        val stored = """
            {
                "template": {"templateId": "template", "name": "Squat", "settings": {}, "plannedSets": []},
                "startedAtEpochMs": 1000
            }
        """.trimIndent()
        val expected = ExerciseResult(
            template = TemplateSnapshot("template", "Squat", TrackingSettingsStep(), emptyList()),
            startedAtEpochMs = 1_000,
        )

        assertEquals(expected, ExerciseResultCodec.decode(stored))
    }

    @Test
    fun shouldIgnoreFieldsAddedByNewerAppVersions() {
        val stored = """
            {
                "template": {"templateId": "t", "name": "Squat", "settings": {}, "plannedSets": [], "addedLater": "x"},
                "startedAtEpochMs": 1000,
                "addedLater": [1, 2]
            }
        """.trimIndent()
        val expected = ExerciseResult(
            template = TemplateSnapshot("t", "Squat", TrackingSettingsStep(), emptyList()),
            startedAtEpochMs = 1_000,
        )

        assertEquals(expected, ExerciseResultCodec.decode(stored))
    }

    @Test
    fun shouldPreserveStoredCountedSetsInDomainAndUpload() {
        val stored = entity(null).copy(countedSets = 3)
        assertEquals(3, stored.toDomain().countedSets)
        val payload = uploadPayload(ExerciseEntity, buildJsonObject { put("counted_sets", stored.countedSets) })
        assertEquals(Json.encodeToJsonElement(3), payload["counted_sets"])
    }

    @Test
    fun shouldPreserveNullResultInDatabaseMappingAndUpload() {
        val stored = ExerciseResultCodec.encode(null)
        assertNull(stored)
        assertNull(entity(stored).toDomain().result)
        val payload = uploadPayload(ExerciseEntity, buildJsonObject { put("result", stored) })
        assertEquals(JsonNull, payload["result"])
    }

    private fun entity(result: String?): ExerciseEntity = ExerciseEntity(
        id = "exercise",
        userId = "user",
        templateId = template.id,
        nameSnapshot = template.name,
        description = null,
        result = result,
        countedSets = ExerciseResultCodec.decode(result)?.sets?.size ?: 0,
        startedAt = timestamp.toEpochMilliseconds(),
        endedAt = null,
        status = "CREATED",
        createdAt = timestamp.toEpochMilliseconds(),
        updatedAt = timestamp.toEpochMilliseconds(),
    )
}
