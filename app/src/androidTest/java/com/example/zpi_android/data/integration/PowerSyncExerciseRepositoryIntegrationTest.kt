package com.example.zpi_android.data.integration

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.ChartSettings
import com.example.zpi_android.domain.exercise.ChartValues
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.Movement
import com.example.zpi_android.domain.exercise.SetCharts
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.Stop
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class PowerSyncExerciseRepositoryIntegrationTest : LocalBackendIntegrationTest() {

    @Test
    fun shouldPersistExerciseWithChartsAndDownloadItOnAnotherClient() = runBlocking<Unit> {
        val writer = newClient()
        val user = writer.signUp()
        val template = template(user.id)
        writer.templates.upsert(template)
        val expected = exercise(template)
        val expectedData = sampleData(requireNotNull(expected.id))

        writer.exercises.upsert(expected)
        writer.exerciseData.upsert(expectedData)
        writer.awaitSync()

        eventually {
            val row = admin.rows("EXERCISE", mapOf("id" to "eq.${expected.id}")).single()
            assertEquals(user.id, row.getValue("user_id").jsonPrimitive.content)
            assertEquals(expected.name, row.getValue("name_snapshot").jsonPrimitive.content)
            val data = admin.rows("DATA", mapOf("exercise_id" to "eq.${expected.id}")).single()
            assertEquals(Json.encodeToJsonElement(expectedData.charts), data["charts"])
            assertEquals(Json.encodeToJsonElement(expectedData.chartSettings), data["chart_settings"])
        }

        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        eventually {
            assertEquals(expected, reader.exercises.getById(requireNotNull(expected.id)))
            assertEquals(listOf(expected), reader.exercises.getAll())
            assertEquals(expectedData, reader.exerciseData.getByExerciseId(requireNotNull(expected.id)))
        }
    }

    @Test
    fun shouldGenerateExerciseIdWhenIdIsMissing() = runBlocking<Unit> {
        val client = newClient()
        val user = client.signUp()
        val template = template(user.id)
        client.templates.upsert(template)
        val expected = exercise(template).copy(id = null)

        client.exercises.upsert(expected)
        val saved = client.exercises.getAll().single()
        assertNotNull(saved.id)
        assertTrue(requireNotNull(saved.id).isNotBlank())
        assertEquals(expected.copy(id = saved.id), saved)
        client.awaitSync()

        eventually {
            assertEquals(1, admin.rows("EXERCISE", mapOf("id" to "eq.${saved.id}")).size)
        }
    }

    @Test
    fun shouldUpdateExerciseAndDataWithoutCreatingDuplicateRows() = runBlocking<Unit> {
        val writer = newClient()
        val user = writer.signUp()
        val firstTemplate = template(user.id)
        val secondTemplate = template(user.id).copy(name = "Updated template")
        writer.templates.upsert(firstTemplate)
        writer.templates.upsert(secondTemplate)
        val initial = exercise(firstTemplate)
        val initialData = sampleData(requireNotNull(initial.id))
        writer.exercises.upsert(initial)
        writer.exerciseData.upsert(initialData)
        writer.awaitSync()
        val initialDataId = admin.rows("DATA", mapOf("exercise_id" to "eq.${initial.id}"))
            .single().getValue("id")
        val secondSet = SetCharts(
            setNumber = 2,
            velocity = ChartData(listOf(0, 400, 700), listOf(ChartValues(ChartKeys.VELOCITY, listOf(0f, 0.45f, 0f)))),
        )
        val updatedData = initialData.copy(
            charts = initialData.charts.withSet(secondSet),
            chartSettings = ChartSettings("Time [s]", "Acceleration [m/s²]"),
            updatedAt = initialData.updatedAt + 1.seconds,
        )
        val updated = initial.copy(
            name = "Updated exercise",
            description = "Updated description",
            templateId = secondTemplate.id,
            status = Exercise.Status.IN_PROGRESS,
            updatedAt = initial.updatedAt + 1.seconds,
        )

        writer.exercises.upsert(updated)
        writer.exerciseData.upsert(updatedData)
        writer.awaitSync()
        eventually {
            val rows = admin.rows("EXERCISE", mapOf("id" to "eq.${initial.id}"))
            assertEquals(1, rows.size)
            assertEquals(secondTemplate.id, rows.single().getValue("template_id").jsonPrimitive.content)
            assertEquals("IN_PROGRESS", rows.single().getValue("status").jsonPrimitive.content)
            val data = admin.rows("DATA", mapOf("exercise_id" to "eq.${initial.id}")).single()
            assertEquals(initialDataId, data.getValue("id"))
            assertEquals(Json.encodeToJsonElement(updatedData.charts), data["charts"])
        }

        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        eventually {
            assertEquals(updated, reader.exercises.getById(requireNotNull(updated.id)))
            assertEquals(updatedData, reader.exerciseData.getByExerciseId(requireNotNull(updated.id)))
        }
    }

    @Test
    fun shouldUpdateOnlyResultAndKeepData() = runBlocking<Unit> {
        val writer = newClient()
        val user = writer.signUp()
        val template = template(user.id)
        writer.templates.upsert(template)
        val saved = exercise(template)
        val savedData = sampleData(requireNotNull(saved.id))
        writer.exercises.upsert(saved)
        writer.exerciseData.upsert(savedData)
        writer.awaitSync()
        val dataBefore = admin.rows("DATA", mapOf("exercise_id" to "eq.${saved.id}")).single()
        val result = ExerciseResult(
            template = TemplateSnapshot(template.id, template.name, TrackingSettingsStep(), emptyList()),
            startedAtEpochMs = saved.createdAt.toEpochMilliseconds(),
            sets = List(2) { index -> SetRecord(index + 1, startedAtEpochMs = 0, durationMs = 1_000) },
        )

        writer.exercises.updateResult(requireNotNull(saved.id), result)
        writer.awaitSync()

        eventually {
            val reloaded = requireNotNull(writer.exercises.getById(requireNotNull(saved.id)))
            assertEquals(result, reloaded.result)
            assertEquals(2, reloaded.countedSets)
            assertEquals(saved.name, reloaded.name)
            assertEquals(savedData, writer.exerciseData.getByExerciseId(requireNotNull(saved.id)))
            assertEquals(dataBefore, admin.rows("DATA", mapOf("exercise_id" to "eq.${saved.id}")).single())
            val row = admin.rows("EXERCISE", mapOf("id" to "eq.${saved.id}")).single()
            assertEquals(Json.encodeToJsonElement(result), row["result"])
            assertEquals(2L, row.getValue("counted_sets").jsonPrimitive.long)
        }
        writer.exercises.updateResult(requireNotNull(saved.id), null)
        writer.awaitSync()
        eventually {
            val cleared = requireNotNull(writer.exercises.getById(requireNotNull(saved.id)))
            assertNull(cleared.result)
            assertEquals(0, cleared.countedSets)
            assertEquals(0L, admin.rows("EXERCISE", mapOf("id" to "eq.${saved.id}"))
                .single().getValue("counted_sets").jsonPrimitive.long)
        }
    }

    @Test
    fun shouldRejectUpdatingResultOfMissingOrForeignExercise() = runBlocking<Unit> {
        val owner = newClient()
        val user = owner.signUp()
        val template = template(user.id)
        owner.templates.upsert(template)
        val saved = exercise(template)
        owner.exercises.upsert(saved)
        owner.awaitSync()
        val stranger = newClient()
        stranger.signUp()

        expectFailure<IllegalArgumentException> { owner.exercises.updateResult(uniqueId(), null) }
        expectFailure<IllegalArgumentException> { stranger.exercises.updateResult(requireNotNull(saved.id), null) }
    }

    @Test
    fun shouldKeepEmptyDataAndDeleteItExplicitly() = runBlocking<Unit> {
        val writer = newClient()
        val user = writer.signUp()
        val template = template(user.id)
        writer.templates.upsert(template)
        val timestamp = now()
        val withEmptyData = exercise(template)
        val emptyData = ExerciseData(id = uniqueId(), exerciseId = requireNotNull(withEmptyData.id), createdAt = timestamp)
        writer.exercises.upsert(withEmptyData)
        writer.exerciseData.upsert(emptyData)
        writer.awaitSync()

        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        eventually {
            assertEquals(withEmptyData, reader.exercises.getById(requireNotNull(withEmptyData.id)))
            assertEquals(emptyData, reader.exerciseData.getByExerciseId(requireNotNull(withEmptyData.id)))
            val row = admin.rows("DATA", mapOf("exercise_id" to "eq.${withEmptyData.id}")).single()
            assertEquals(Json.encodeToJsonElement(ExerciseCharts()), row["charts"])
            assertEquals(JsonNull, row["chart_settings"])
        }

        val withoutData = withEmptyData.copy(updatedAt = withEmptyData.updatedAt + 1.seconds)
        writer.exerciseData.delete(writer.exercises.upsert(withoutData))
        writer.awaitSync()
        eventually {
            assertEquals(withoutData, reader.exercises.getById(requireNotNull(withoutData.id)))
            assertNull(reader.exerciseData.getByExerciseId(requireNotNull(withoutData.id)))
            assertTrue(admin.rows("DATA", mapOf("exercise_id" to "eq.${withoutData.id}")).isEmpty())
        }
    }

    @Test
    fun shouldPersistEveryExerciseStatusAndExplicitEndTime() = runBlocking<Unit> {
        val writer = newClient()
        val user = writer.signUp()
        val template = template(user.id)
        writer.templates.upsert(template)
        val exercises = Exercise.Status.entries.map { status ->
            val exercise = exercise(template)
            exercise.copy(status = status,
                endedAt = if (status == Exercise.Status.FINISHED) exercise.startedAt + 1.seconds else null)
        }
        exercises.forEach { writer.exercises.upsert(it) }
        writer.awaitSync()

        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        eventually {
            exercises.forEach { expected ->
                assertEquals(expected, reader.exercises.getById(requireNotNull(expected.id)))
                val row = admin.rows("EXERCISE", mapOf("id" to "eq.${expected.id}")).single()
                assertEquals(expected.status.name, row.getValue("status").jsonPrimitive.content)
                if (expected.status == Exercise.Status.FINISHED) {
                    assertEquals(requireNotNull(expected.endedAt).toEpochMilliseconds(), row.getValue("ended_at").jsonPrimitive.long)
                } else {
                    assertEquals(JsonNull, row["ended_at"])
                }
            }
        }
    }

    @Test
    fun shouldReturnExercisesFromNewestToOldestAndKeepStartTimeWhenFinished() = runBlocking<Unit> {
        val writer = newClient()
        val user = writer.signUp()
        val template = template(user.id)
        writer.templates.upsert(template)
        val timestamp = now()
        val older = exercise(template).copy(startedAt = timestamp - 2.seconds, createdAt = timestamp - 2.seconds, updatedAt = timestamp - 2.seconds)
        val newer = exercise(template).copy(startedAt = timestamp - 1.seconds, createdAt = timestamp - 1.seconds, updatedAt = timestamp - 1.seconds)
        writer.exercises.upsert(older)
        writer.exercises.upsert(newer)
        writer.awaitSync()
        val finished = older.copy(status = Exercise.Status.FINISHED, endedAt = timestamp, updatedAt = timestamp)

        writer.exercises.upsert(finished)
        writer.awaitSync()

        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        eventually {
            assertEquals(listOf(newer, finished), reader.exercises.getAll())
            val row = admin.rows("EXERCISE", mapOf("id" to "eq.${older.id}")).single()
            assertEquals(older.createdAt.toEpochMilliseconds(), row.getValue("started_at").jsonPrimitive.long)
            assertEquals(timestamp.toEpochMilliseconds(), row.getValue("ended_at").jsonPrimitive.long)
        }
    }

    @Test
    fun shouldDeleteExerciseAndItsDataFromBackendAndAnotherClient() = runBlocking<Unit> {
        val writer = newClient()
        val user = writer.signUp()
        val template = template(user.id)
        writer.templates.upsert(template)
        val exercise = exercise(template)
        val id = requireNotNull(exercise.id)
        writer.exercises.upsert(exercise)
        writer.exerciseData.upsert(sampleData(id))
        writer.awaitSync()
        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        eventually {
            assertNotNull(reader.exercises.getById(id))
            assertNotNull(reader.exerciseData.getByExerciseId(id))
        }

        writer.exercises.deleteById(id)
        writer.awaitSync()

        eventually {
            assertNull(reader.exercises.getById(id))
            assertNull(reader.exerciseData.getByExerciseId(id))
            assertTrue(reader.exercises.getAll().isEmpty())
            assertTrue(admin.rows("EXERCISE", mapOf("id" to "eq.$id")).isEmpty())
            assertTrue(admin.rows("DATA", mapOf("exercise_id" to "eq.$id")).isEmpty())
            assertNotNull(reader.templates.getById(template.id))
        }
        expectFailure<IllegalArgumentException> { writer.exercises.deleteById(id) }
    }

    @Test
    fun shouldHideOtherUsersExercisesAndRejectTheirTemplate() = runBlocking<Unit> {
        val owner = newClient()
        val user = owner.signUp()
        val template = template(user.id)
        owner.templates.upsert(template)
        val exercise = exercise(template)
        owner.exercises.upsert(exercise)
        owner.exerciseData.upsert(sampleData(requireNotNull(exercise.id)))
        owner.awaitSync()
        val synchronizationMarkerId = uniqueId()
        admin.insert("DEVICE", buildJsonObject {
            put("id", synchronizationMarkerId)
            put("name", "Exercise isolation synchronization marker")
            put("firmware_version", "1.0.0")
        })

        val other = newClient()
        other.signUp()
        other.awaitSync()
        eventually { assertNotNull(other.devices.getById(synchronizationMarkerId)) }

        assertNull(other.exercises.getById(requireNotNull(exercise.id)))
        assertNull(other.exerciseData.getByExerciseId(requireNotNull(exercise.id)))
        assertTrue(other.exercises.getAll().isEmpty())
        assertNull(other.templates.getById(template.id))
        expectFailure<IllegalArgumentException> { other.exercises.upsert(exercise.copy(id = uniqueId())) }
        expectFailure<IllegalArgumentException> { other.exercises.deleteById(requireNotNull(exercise.id)) }
        assertEquals(exercise, owner.exercises.getById(requireNotNull(exercise.id)))
    }

    @Test
    fun shouldRejectMissingTemplateAndTemplateWithoutSteps() = runBlocking<Unit> {
        val client = newClient()
        val user = client.signUp()
        val missingTemplate = template(user.id)
        val missingExercise = exercise(missingTemplate)
        expectFailure<IllegalArgumentException> { client.exercises.upsert(missingExercise) }
        assertNull(client.exercises.getById(requireNotNull(missingExercise.id)))

        val emptyTemplate = template(user.id).copy(sequenceJson = emptyList())
        client.templates.upsert(emptyTemplate)
        val emptyExercise = exercise(emptyTemplate)
        expectFailure<IllegalArgumentException> { client.exercises.upsert(emptyExercise) }
        assertNull(client.exercises.getById(requireNotNull(emptyExercise.id)))
        client.awaitSync()
        assertTrue(admin.rows("EXERCISE", mapOf("user_id" to "eq.${user.id}")).isEmpty())
    }

    @Test
    fun shouldRejectInvalidExerciseAndDataTimestampsWithoutChangingSavedExercise() = runBlocking<Unit> {
        val client = newClient()
        val user = client.signUp()
        val template = template(user.id)
        client.templates.upsert(template)
        val saved = exercise(template)
        val savedData = sampleData(requireNotNull(saved.id))
        client.exercises.upsert(saved)
        client.exerciseData.upsert(savedData)
        client.awaitSync()

        expectFailure<IllegalArgumentException> {
            client.exercises.upsert(saved.copy(name = "Invalid", updatedAt = saved.createdAt - 1.seconds))
        }
        expectFailure<IllegalArgumentException> {
            client.exerciseData.upsert(savedData.copy(updatedAt = savedData.createdAt - 1.seconds))
        }

        assertEquals(saved, client.exercises.getById(requireNotNull(saved.id)))
        assertEquals(savedData, client.exerciseData.getByExerciseId(requireNotNull(saved.id)))
        client.awaitSync()
        assertEquals(saved.name, admin.rows("EXERCISE", mapOf("id" to "eq.${saved.id}"))
            .single().getValue("name_snapshot").jsonPrimitive.content)
    }

    @Test
    fun shouldRemoveExerciseAndDataWhenDeletedInBackend() = runBlocking<Unit> {
        val client = newClient()
        val user = client.signUp()
        val template = template(user.id)
        client.templates.upsert(template)
        val exercise = exercise(template)
        val id = requireNotNull(exercise.id)
        val data = sampleData(id)
        client.exercises.upsert(exercise)
        client.exerciseData.upsert(data)
        client.awaitSync()
        assertEquals(exercise, client.exercises.getById(id))
        assertEquals(data, client.exerciseData.getByExerciseId(id))

        admin.delete("EXERCISE", id)
        eventually {
            assertNull(client.exercises.getById(id))
            assertNull(client.exerciseData.getByExerciseId(id))
            assertTrue(client.exercises.getAll().isEmpty())
        }
        expectFailure<IllegalArgumentException> { client.exercises.updateResult(id, null) }
    }

    @Test
    fun shouldHideExerciseWhenItsTemplateIsSoftDeleted() = runBlocking<Unit> {
        val client = newClient()
        val user = client.signUp()
        val template = template(user.id)
        client.templates.upsert(template)
        val exercise = exercise(template)
        client.exercises.upsert(exercise)
        client.exerciseData.upsert(sampleData(requireNotNull(exercise.id)))
        client.awaitSync()

        admin.update("EXERCISE_TEMPLATE", template.id, buildJsonObject {
            put("deleted_at", now().toEpochMilliseconds())
        })

        eventually {
            assertNull(client.exercises.getById(requireNotNull(exercise.id)))
            assertNull(client.exerciseData.getByExerciseId(requireNotNull(exercise.id)))
            assertTrue(client.exercises.getAll().isEmpty())
        }
        expectFailure<IllegalArgumentException> { client.exercises.upsert(exercise.copy(name = "Changed")) }
        expectFailure<IllegalArgumentException> { client.exercises.deleteById(requireNotNull(exercise.id)) }
    }

    @Test
    fun shouldRejectSavingExerciseWithoutSignedInUser() = runBlocking<Unit> {
        val client = newClient()
        val user = client.signUp()
        val template = template(user.id)
        client.templates.upsert(template)
        client.awaitSync()
        client.signOut()

        expectFailure<IllegalArgumentException> { client.exercises.upsert(exercise(template)) }
        assertTrue(client.exercises.getAll().isEmpty())
        assertNull(client.exercises.getById(uniqueId()))
    }

    private fun template(userId: String): ExerciseTemplate = ExerciseTemplate(
        id = uniqueId(),
        userId = userId,
        name = "Integration exercise template",
        description = "Template for repository integration test",
        sequenceJson = listOf(Stop(250), Movement(Movement.Direction.UP)),
        createdAt = now(),
    )

    private fun exercise(template: ExerciseTemplate): Exercise = Exercise(
        id = uniqueId(),
        name = "Integration exercise",
        templateId = template.id,
        status = Exercise.Status.CREATED,
        createdAt = now(),
    )

    private fun sampleData(exerciseId: String): ExerciseData = ExerciseData(
        id = uniqueId(),
        exerciseId = exerciseId,
        charts = ExerciseCharts(
            sets = listOf(
                SetCharts(
                    setNumber = 1,
                    velocity = ChartData(
                        timesMs = listOf(0, 400, 900),
                        series = listOf(ChartValues(ChartKeys.VELOCITY, listOf(0f, 0.62f, 0f))),
                    ),
                    acceleration = ChartData(
                        timesMs = listOf(0, 300, 900),
                        series = listOf(
                            ChartValues(ChartKeys.LEFT, listOf(0f, 2.5f, 0.1f)),
                            ChartValues(ChartKeys.RIGHT, listOf(0f, 2.25f, 0.2f)),
                        ),
                    ),
                ),
            ),
        ),
        chartSettings = ChartSettings("Time", "Acceleration"),
        createdAt = now(),
    )

    private fun now(): Instant = Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds())
}
