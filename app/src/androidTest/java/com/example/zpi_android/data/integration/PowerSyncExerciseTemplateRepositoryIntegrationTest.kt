package com.example.zpi_android.data.integration

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.Movement
import com.example.zpi_android.domain.exercise.Stop
import com.powersync.db.getString
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class PowerSyncExerciseTemplateRepositoryIntegrationTest : LocalBackendIntegrationTest() {

    @Test
    fun shouldPersistTemplateWithDevicesAndDownloadItOnAnotherClient() = runBlocking<Unit> {
        val devices = listOf(seedDevice(), seedDevice()).sortedBy { it.id }
        val writer = newClient()
        val user = writer.signUp()
        eventually { devices.forEach { assertEquals(it, writer.devices.getById(it.id)) } }
        val expected = template(user.id).copy(
            description = "Ćwiczenie z czujnikami",
            minAppVersion = 7,
            requiredDevices = devices,
        )

        writer.templates.upsert(expected)
        writer.awaitSync()

        eventually {
            val row = admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${expected.id}")).single()
            assertEquals(user.id, row.getValue("user_id").jsonPrimitive.content)
            assertEquals(expected.description, row.getValue("description").jsonPrimitive.content)
            assertEquals(Json.encodeToJsonElement(expected.sequenceJson), row["sequence_json"])
            assertEquals(devices.map { it.id }.toSet(), deviceIdsFor(expected.id))
        }
        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        eventually {
            assertEquals(expected, reader.templates.getById(expected.id))
            assertEquals(expected, reader.templates.getAvailable().single { it.id == expected.id })
        }
    }

    @Test
    fun shouldReplaceRequiredDevicesWithoutDuplicatingUnchangedLinks() = runBlocking<Unit> {
        val first = seedDevice()
        val retained = seedDevice()
        val added = seedDevice()
        val writer = newClient()
        val user = writer.signUp()
        eventually { listOf(first, retained, added).forEach { assertNotNull(writer.devices.getById(it.id)) } }
        val initial = template(user.id).copy(requiredDevices = listOf(first, retained))
        writer.templates.upsert(initial)
        writer.awaitSync()
        val retainedLinkId = admin.rows("EXERCISE_TEMPLATE_DEVICE", mapOf(
            "id_exercise_template" to "eq.${initial.id}",
            "id_device" to "eq.${retained.id}",
        )).single().getValue("id")
        val updated = initial.copy(
            name = "Updated template",
            description = "Updated description",
            minAppVersion = 2,
            sequenceJson = listOf(Movement(Movement.Direction.DOWN), Stop(500)),
            requiredDevices = listOf(retained, added, retained),
            updatedAt = initial.updatedAt + 1.seconds,
        )

        writer.templates.upsert(updated)
        writer.awaitSync()

        eventually {
            val links = admin.rows("EXERCISE_TEMPLATE_DEVICE", mapOf("id_exercise_template" to "eq.${initial.id}"))
            assertEquals(2, links.size)
            assertEquals(setOf(retained.id, added.id), deviceIdsFor(initial.id))
            assertEquals(retainedLinkId, links.single {
                it.getValue("id_device").jsonPrimitive.content == retained.id
            }.getValue("id"))
        }

        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        val expected = updated.copy(requiredDevices = listOf(retained, added).sortedBy { it.id })
        eventually { assertEquals(expected, reader.templates.getById(expected.id)) }

        val withoutDevices = expected.copy(requiredDevices = emptyList(), updatedAt = expected.updatedAt + 1.seconds)
        writer.templates.upsert(withoutDevices)
        writer.awaitSync()
        eventually {
            assertEquals(withoutDevices, reader.templates.getById(expected.id))
            assertTrue(deviceIdsFor(initial.id).isEmpty())
        }
    }

    @Test
    fun shouldPersistEmptySequenceAndNullableTemplateFields() = runBlocking<Unit> {
        val writer = newClient()
        val user = writer.signUp()
        val expected = template(user.id).copy(sequenceJson = emptyList())

        writer.templates.upsert(expected)
        writer.awaitSync()

        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        eventually {
            assertEquals(expected, reader.templates.getById(expected.id))
            val row = admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${expected.id}")).single()
            assertEquals(JsonNull, row["description"])
            assertEquals(JsonNull, row["min_app_version"])
            assertEquals(Json.encodeToJsonElement(expected.sequenceJson), row["sequence_json"])
            assertTrue(deviceIdsFor(expected.id).isEmpty())
        }
    }

    @Test
    fun shouldDeleteTemplateWithItsDeviceLinksExercisesAndData() = runBlocking<Unit> {
        val device = seedDevice()
        val writer = newClient()
        val user = writer.signUp()
        eventually { assertNotNull(writer.devices.getById(device.id)) }
        val template = template(user.id).copy(requiredDevices = listOf(device))
        writer.templates.upsert(template)
        val exerciseId = uniqueId()
        val timestamp = now()
        writer.exercises.upsert(Exercise(
            id = exerciseId,
            name = "Exercise removed with template",
            templateId = template.id,
            status = Exercise.Status.CREATED,
            createdAt = timestamp,
        ))
        writer.exerciseData.upsert(ExerciseData(id = uniqueId(), exerciseId = exerciseId, createdAt = timestamp))
        writer.awaitSync()
        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        eventually {
            assertNotNull(reader.templates.getById(template.id))
            assertNotNull(reader.exercises.getById(exerciseId))
        }

        writer.templates.deleteById(template.id)
        writer.awaitSync()

        eventually {
            assertNull(reader.templates.getById(template.id))
            assertFalse(reader.templates.getAvailable().any { it.id == template.id })
            assertNull(reader.exercises.getById(exerciseId))
            assertTrue(admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${template.id}")).isEmpty())
            assertTrue(deviceIdsFor(template.id).isEmpty())
            assertTrue(admin.rows("EXERCISE", mapOf("id" to "eq.$exerciseId")).isEmpty())
            assertTrue(admin.rows("DATA", mapOf("exercise_id" to "eq.$exerciseId")).isEmpty())
            assertEquals(device, reader.devices.getById(device.id))
        }
        expectFailure<IllegalArgumentException> { writer.templates.deleteById(template.id) }
    }

    @Test
    fun shouldSynchronizeOwnedTemplateDeletedDirectlyInBackend() = runBlocking<Unit> {
        val writer = newClient()
        val user = writer.signUp()
        val removed = template(user.id)
        val retained = template(user.id).copy(name = "Template retained after backend deletion")
        writer.templates.upsert(removed)
        writer.templates.upsert(retained)
        writer.awaitSync()

        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        val clients = listOf(writer, reader)
        eventually {
            val row = admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${removed.id}")).single()
            assertEquals(user.id, row.getValue("user_id").jsonPrimitive.content)
            for (client in clients) {
                assertEquals(removed, client.templates.getById(removed.id))
                assertTrue(client.templates.getAvailable().contains(removed))
                assertEquals(retained, client.templates.getById(retained.id))
            }
        }

        // Delete externally using the admin API, without any local repository write.
        admin.delete("EXERCISE_TEMPLATE", removed.id)

        eventually {
            assertTrue(admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${removed.id}")).isEmpty())
            for (client in clients) {
                assertEquals(user, client.auth.user.value)
                assertNull(client.templates.getById(removed.id))
                assertFalse(client.templates.getAvailable().any { it.id == removed.id })
                assertTrue(client.database.getAll(
                    "SELECT id FROM EXERCISE_TEMPLATE WHERE id = ?",
                    listOf(removed.id),
                ) { it.getString("id") }.isEmpty())
                assertEquals(retained, client.templates.getById(retained.id))
                assertTrue(client.templates.getAvailable().contains(retained))
            }
        }
    }

    @Test
    fun shouldExposeSharedTemplatesToBothUsersAndRejectChangingThem() = runBlocking<Unit> {
        val shared = seedSharedTemplate()
        val first = newClient()
        val firstUser = first.signUp()
        val second = newClient()
        second.signUp()

        eventually {
            assertEquals(shared, first.templates.getById(shared.id))
            assertEquals(shared, second.templates.getById(shared.id))
            assertTrue(first.templates.getAvailable().contains(shared))
            assertTrue(second.templates.getAvailable().contains(shared))
        }
        expectFailure<IllegalArgumentException> { first.templates.upsert(shared.copy(name = "Changed")) }
        expectFailure<IllegalArgumentException> {
            first.templates.upsert(shared.copy(userId = firstUser.id, name = "Taken over"))
        }
        expectFailure<IllegalArgumentException> { first.templates.deleteById(shared.id) }
        expectFailure<IllegalArgumentException> {
            first.exercises.upsert(Exercise(
                id = uniqueId(),
                name = "Exercise using shared template",
                templateId = shared.id,
                status = Exercise.Status.CREATED,
                createdAt = now(),
            ))
        }
        assertEquals(shared, first.templates.getById(shared.id))
        assertEquals(shared.name, admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${shared.id}"))
            .single().getValue("name").jsonPrimitive.content)
    }

    @Test
    fun shouldExcludeDeletedSharedTemplateAndItsDeviceLinksFromSynchronization() = runBlocking<Unit> {
        val shared = seedSharedTemplate()
        val existingClient = newClient()
        existingClient.signUp()
        existingClient.awaitSync()
        eventually { assertEquals(shared, existingClient.templates.getById(shared.id)) }

        val deletedAt = now().toEpochMilliseconds()
        admin.update("EXERCISE_TEMPLATE", shared.id, buildJsonObject { put("deleted_at", deletedAt) })
        eventually { assertTemplateAndLinksAbsentFromLocalDatabase(existingClient, shared.id) }

        val active = seedSharedTemplate()
        val freshClient = newClient()
        freshClient.signUp()
        freshClient.awaitSync()
        eventually {
            assertEquals(active, freshClient.templates.getById(active.id))
            assertTemplateAndLinksAbsentFromLocalDatabase(freshClient, shared.id)
        }

        val serverTemplate = admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${shared.id}")).single()
        assertEquals(deletedAt, serverTemplate.getValue("deleted_at").jsonPrimitive.long)
        assertEquals(shared.requiredDevices.map { it.id }.toSet(), deviceIdsFor(shared.id))
    }

    @Test
    fun shouldRejectSharedTemplateForExercise() = runBlocking<Unit> {
        val shared = seedSharedTemplate()
        val client = newClient()
        val user = client.signUp()
        eventually { assertEquals(shared, client.templates.getById(shared.id)) }
        val exercise = Exercise(
            id = uniqueId(),
            name = "Exercise with shared template",
            templateId = shared.id,
            status = Exercise.Status.CREATED,
            createdAt = now(),
        )

        expectFailure<IllegalArgumentException> { client.exercises.upsert(exercise) }

        assertNull(client.database.getOptional("SELECT id FROM EXERCISE WHERE id = ?", listOf(exercise.id)) {
            it.getString("id")
        })
        assertNull(client.database.getOptional("SELECT id FROM DATA WHERE exercise_id = ?", listOf(exercise.id)) {
            it.getString("id")
        })
        assertNull(client.database.getCrudBatch(limit = 1))
        assertEquals(shared, client.templates.getById(shared.id))
        client.awaitSync()
        assertTrue(admin.rows("EXERCISE", mapOf("id" to "eq.${exercise.id}")).isEmpty())
    }

    @Test
    fun shouldCopySharedTemplateAndSynchronizeItsPrivateExerciseOnlyToTheOwner() = runBlocking<Unit> {
        val shared = seedSharedTemplate()
        val writer = newClient()
        val user = writer.signUp()
        eventually { assertEquals(shared, writer.templates.getById(shared.id)) }
        val timestamp = now()
        val copy = shared.copy(
            id = uniqueId(),
            userId = user.id,
            name = "Private copy of shared template",
            createdAt = timestamp,
            updatedAt = timestamp,
        )
        writer.templates.upsert(copy)
        val exercise = Exercise(
            id = uniqueId(),
            name = "Exercise based on private copy",
            templateId = copy.id,
            status = Exercise.Status.CREATED,
            createdAt = now(),
        )
        val data = ExerciseData(id = uniqueId(), exerciseId = requireNotNull(exercise.id), createdAt = now())
        writer.exercises.upsert(exercise)
        writer.exerciseData.upsert(data)
        writer.awaitSync()

        val reader = newClient()
        reader.auth.signIn(requireNotNull(user.email), PASSWORD)
        reader.awaitSync()
        eventually {
            assertEquals(copy, reader.templates.getById(copy.id))
            assertEquals(exercise, reader.exercises.getById(requireNotNull(exercise.id)))
            assertEquals(data, reader.exerciseData.getByExerciseId(requireNotNull(exercise.id)))
            assertEquals(shared, reader.templates.getById(shared.id))
        }
        assertEquals(shared.requiredDevices.map { it.id }.toSet(), deviceIdsFor(copy.id))
        assertEquals(user.id, admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${copy.id}"))
            .single().getValue("user_id").jsonPrimitive.content)
        assertEquals(JsonNull, admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${shared.id}"))
            .single().getValue("user_id"))

        val updatedCopy = copy.copy(name = "Updated private copy", updatedAt = copy.updatedAt + 1.seconds)
        writer.templates.upsert(updatedCopy)
        val updatedExercise = exercise.copy(
            name = "Updated private exercise",
            templateId = updatedCopy.id,
            status = Exercise.Status.IN_PROGRESS,
            updatedAt = exercise.updatedAt + 1.seconds,
        )
        writer.exercises.upsert(updatedExercise)
        expectFailure<IllegalArgumentException> {
            writer.exercises.upsert(updatedExercise.copy(templateId = shared.id))
        }
        writer.awaitSync()
        eventually {
            assertEquals(updatedExercise, reader.exercises.getById(requireNotNull(exercise.id)))
            assertEquals(data, reader.exerciseData.getByExerciseId(requireNotNull(exercise.id)))
            assertEquals(shared, reader.templates.getById(shared.id))
        }

        val other = newClient()
        other.signUp()
        other.awaitSync()
        eventually { assertEquals(shared, other.templates.getById(shared.id)) }
        assertNull(other.database.getOptional("SELECT id FROM EXERCISE_TEMPLATE WHERE id = ?", listOf(copy.id)) {
            it.getString("id")
        })
        assertNull(other.database.getOptional("SELECT id FROM EXERCISE WHERE id = ?", listOf(exercise.id)) {
            it.getString("id")
        })
        assertNull(other.database.getOptional("SELECT id FROM DATA WHERE exercise_id = ?", listOf(exercise.id)) {
            it.getString("id")
        })
    }

    @Test
    fun shouldHideOtherUsersTemplatesAndRejectWritingForAnotherOwner() = runBlocking<Unit> {
        val owner = newClient()
        val user = owner.signUp()
        val privateTemplate = template(user.id)
        owner.templates.upsert(privateTemplate)
        owner.awaitSync()
        val synchronizationMarker = seedDevice()
        val other = newClient()
        other.signUp()
        other.awaitSync()
        eventually { assertNotNull(other.devices.getById(synchronizationMarker.id)) }

        assertNull(other.templates.getById(privateTemplate.id))
        assertFalse(other.templates.getAvailable().any { it.id == privateTemplate.id })
        expectFailure<IllegalArgumentException> { other.templates.upsert(privateTemplate.copy(name = "Changed")) }
        expectFailure<IllegalArgumentException> { other.templates.upsert(template(user.id)) }
        expectFailure<IllegalArgumentException> { other.templates.deleteById(privateTemplate.id) }
        assertEquals(privateTemplate, owner.templates.getById(privateTemplate.id))
    }

    @Test
    fun shouldRejectMissingOrDeletedDevicesWithoutChangingTemplateAndLinks() = runBlocking<Unit> {
        val active = seedDevice()
        val deleted = seedDevice(deletedAt = now())
        val client = newClient()
        val user = client.signUp()
        eventually { assertNotNull(client.devices.getById(active.id)) }
        val saved = template(user.id).copy(requiredDevices = listOf(active))
        client.templates.upsert(saved)
        client.awaitSync()

        val missing = Device(uniqueId(), "Missing sensor", "1.0.0")
        for (invalidDevice in listOf(missing, deleted)) {
            expectFailure<IllegalArgumentException> {
                client.templates.upsert(saved.copy(
                    name = "Invalid device",
                    requiredDevices = listOf(active, invalidDevice),
                ))
            }
            assertEquals(saved, client.templates.getById(saved.id))
        }
        client.awaitSync()
        assertEquals(setOf(active.id), deviceIdsFor(saved.id))
        assertEquals(saved.name, admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${saved.id}"))
            .single().getValue("name").jsonPrimitive.content)
    }

    @Test
    fun shouldRejectBlankRequiredDeviceIdWithoutCreatingTemplate() = runBlocking<Unit> {
        val client = newClient()
        val user = client.signUp()
        val invalid = template(user.id).copy(requiredDevices = listOf(Device(" ", "Invalid", "1.0.0")))

        expectFailure<IllegalArgumentException> { client.templates.upsert(invalid) }

        assertNull(client.templates.getById(invalid.id))
        client.awaitSync()
        assertTrue(admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${invalid.id}")).isEmpty())
    }

    @Test
    fun shouldRejectUpdatedAtBeforeCreatedAtWithoutChangingTemplate() = runBlocking<Unit> {
        val client = newClient()
        val user = client.signUp()
        val saved = template(user.id)
        client.templates.upsert(saved)
        client.awaitSync()

        expectFailure<IllegalArgumentException> {
            client.templates.upsert(saved.copy(name = "Invalid", updatedAt = saved.createdAt - 1.seconds))
        }

        assertEquals(saved, client.templates.getById(saved.id))
        assertEquals(saved.name, admin.rows("EXERCISE_TEMPLATE", mapOf("id" to "eq.${saved.id}"))
            .single().getValue("name").jsonPrimitive.content)
    }

    @Test
    fun shouldHideDeletedTemplateAndExcludeDeletedRequiredDevices() = runBlocking<Unit> {
        val active = seedDevice()
        val removed = seedDevice()
        val client = newClient()
        val user = client.signUp()
        eventually { listOf(active, removed).forEach { assertNotNull(client.devices.getById(it.id)) } }
        val template = template(user.id).copy(requiredDevices = listOf(active, removed).sortedBy { it.id })
        client.templates.upsert(template)
        client.awaitSync()

        admin.update("DEVICE", removed.id, buildJsonObject { put("deleted_at", now().toEpochMilliseconds()) })
        eventually {
            assertEquals(template.copy(requiredDevices = listOf(active)), client.templates.getById(template.id))
        }
        admin.update("EXERCISE_TEMPLATE", template.id, buildJsonObject {
            put("deleted_at", now().toEpochMilliseconds())
        })
        eventually {
            assertNull(client.templates.getById(template.id))
            assertFalse(client.templates.getAvailable().any { it.id == template.id })
        }
        expectFailure<IllegalArgumentException> { client.templates.upsert(template.copy(name = "Restored")) }
        expectFailure<IllegalArgumentException> { client.templates.deleteById(template.id) }
    }

    @Test
    fun shouldRejectSavingTemplateWithoutSignedInUser() = runBlocking<Unit> {
        val client = newClient()
        val user = client.signUp()
        client.awaitSync()
        client.signOut()

        expectFailure<IllegalArgumentException> { client.templates.upsert(template(user.id)) }
        assertNull(client.templates.getById(uniqueId()))
    }

    private fun template(userId: String?): ExerciseTemplate = ExerciseTemplate(
        id = uniqueId(),
        userId = userId,
        name = "Integration exercise template",
        sequenceJson = listOf(Stop(250), Movement(Movement.Direction.LEFT), Movement(Movement.Direction.RIGHT)),
        createdAt = now(),
    )

    private suspend fun seedDevice(deletedAt: Instant? = null): Device {
        val device = Device(uniqueId(), "Integration sensor", "1.2.3")
        admin.insert("DEVICE", buildJsonObject {
            put("id", device.id)
            put("name", device.name)
            put("firmware_version", device.firmwareVersion)
            put("deleted_at", deletedAt?.let { kotlinx.serialization.json.JsonPrimitive(it.toEpochMilliseconds()) } ?: JsonNull)
        })
        return device
    }

    private suspend fun seedTemplate(template: ExerciseTemplate) {
        admin.insert("EXERCISE_TEMPLATE", buildJsonObject {
            put("id", template.id)
            put("user_id", template.userId?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
            put("name", template.name)
            put("sequence_json", Json.encodeToJsonElement(template.sequenceJson))
            put("created_at", template.createdAt.toEpochMilliseconds())
            put("updated_at", template.updatedAt.toEpochMilliseconds())
        })
    }

    private suspend fun seedSharedTemplate(): ExerciseTemplate {
        val device = seedDevice()
        val shared = template(userId = null).copy(requiredDevices = listOf(device))
        seedTemplate(shared)
        admin.insert("EXERCISE_TEMPLATE_DEVICE", buildJsonObject {
            put("id", uniqueId())
            put("id_exercise_template", shared.id)
            put("id_device", device.id)
        })
        return shared
    }

    private suspend fun deviceIdsFor(templateId: String): Set<String> = admin.rows(
        "EXERCISE_TEMPLATE_DEVICE", mapOf("id_exercise_template" to "eq.$templateId"),
    ).map { it.getValue("id_device").jsonPrimitive.content }.toSet()

    private suspend fun assertTemplateAndLinksAbsentFromLocalDatabase(client: RepositoryTestClient, templateId: String) {
        assertNull(client.database.getOptional("SELECT id FROM EXERCISE_TEMPLATE WHERE id = ?", listOf(templateId)) {
            it.getString("id")
        })
        val linkIds = client.database.getAll(
            "SELECT id FROM EXERCISE_TEMPLATE_DEVICE WHERE id_exercise_template = ?",
            listOf(templateId),
        ) { it.getString("id") }
        assertTrue(linkIds.isEmpty())
    }

    private fun now(): Instant = Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds())
}
