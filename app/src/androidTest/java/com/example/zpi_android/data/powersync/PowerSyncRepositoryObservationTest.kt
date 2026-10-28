package com.example.zpi_android.data.powersync

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.powersync.device.PowerSyncDeviceRepository
import com.example.zpi_android.data.powersync.exercise.PowerSyncExerciseRepository
import com.example.zpi_android.data.powersync.exercise.PowerSyncExerciseTemplateRepository
import com.example.zpi_android.domain.auth.AuthState
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.auth.SignUpOutcome
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.device.IDeviceRepository
import com.example.zpi_android.domain.exercise.ChartSettings
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.Stop
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.powersync.PowerSyncDatabase
import com.powersync.inMemory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Instant

/** Uses the real local database without a backend or an authenticated network session. */
@RunWith(AndroidJUnit4::class)
class PowerSyncRepositoryObservationTest {
    private val databaseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val auth = TestAuthRepository()
    private lateinit var database: PowerSyncDatabase
    private lateinit var devices: IDeviceRepository
    private lateinit var templates: IExerciseTemplateRepository
    private lateinit var exercises: IExerciseRepository
    private val timestamp = Instant.fromEpochMilliseconds(1_700_000_000_000)

    @Before
    fun setUp() {
        database = PowerSyncDatabase.inMemory(ZpiSchema, databaseScope)
        devices = PowerSyncDeviceRepository(database)
        templates = PowerSyncExerciseTemplateRepository(database, auth)
        exercises = PowerSyncExerciseRepository(database, auth)
    }

    @After
    fun tearDown() = runBlocking {
        observerScope.coroutineContext[Job]?.cancelAndJoin()
        try {
            database.close()
        } finally {
            databaseScope.coroutineContext[Job]?.cancelAndJoin()
        }
    }

    @Test
    fun shouldObserveDeviceInsertionUpdateAndSoftDeletion() = runBlocking {
        val all = devices.observeAll().produceIn(observerScope)
        val selected = devices.observeById("device").produceIn(observerScope)
        assertEquals(emptyList<Device>(), all.next())
        assertNull(selected.next())

        val initial = Device("device", "Sensor", "1.0")
        insertDevice(initial)
        assertEquals(listOf(initial), all.next())
        assertEquals(initial, selected.next())

        val updated = initial.copy(name = "Updated sensor", firmwareVersion = "2.0")
        database.execute("UPDATE DEVICE SET name = ?, firmware_version = ? WHERE id = ?",
            listOf(updated.name, updated.firmwareVersion, updated.id))
        assertEquals(listOf(updated), all.next())
        assertEquals(updated, selected.next())

        database.execute("UPDATE DEVICE SET deleted_at = ? WHERE id = ?", listOf(1L, initial.id))
        assertEquals(emptyList<Device>(), all.next())
        assertNull(selected.next())
    }

    @Test
    fun shouldObserveTemplateDeviceLinksDeviceChangesAndDeletion() = runBlocking {
        val all = templates.observeAvailable().produceIn(observerScope)
        val selected = templates.observeById("template").produceIn(observerScope)
        assertEquals(emptyList<ExerciseTemplate>(), all.next())
        assertNull(selected.next())

        val device = Device("device", "Sensor", "1.0")
        insertDevice(device)
        val initial = template("template", "first").copy(requiredDevices = listOf(device))
        templates.upsert(initial)
        assertEquals(listOf(initial), all.next())
        assertEquals(initial, selected.next())

        val renamed = device.copy(name = "Renamed sensor")
        database.execute("UPDATE DEVICE SET name = ? WHERE id = ?", listOf(renamed.name, device.id))
        val updated = initial.copy(requiredDevices = listOf(renamed))
        assertEquals(listOf(updated), all.next())
        assertEquals(updated, selected.next())

        database.execute("UPDATE DEVICE SET deleted_at = ? WHERE id = ?", listOf(1L, device.id))
        val withoutDevices = initial.copy(requiredDevices = emptyList())
        assertEquals(listOf(withoutDevices), all.next())
        assertEquals(withoutDevices, selected.next())

        templates.deleteById(initial.id)
        assertEquals(emptyList<ExerciseTemplate>(), all.next())
        assertNull(selected.next())
    }

    @Test
    fun shouldPersistObserveUpdateAndClearResultWithoutRemovingData() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val all = exercises.observeAll().produceIn(observerScope)
        val selected = exercises.observeById("exercise").produceIn(observerScope)
        assertEquals(emptyList<Exercise>(), all.next())
        assertNull(selected.next())
        val result = ExerciseResult(
            template = TemplateSnapshot(template.id, template.name, TrackingSettingsStep(), emptyList()),
            startedAtEpochMs = timestamp.toEpochMilliseconds(),
        )
        val initial = exercise("exercise", template).copy(result = result)

        exercises.upsert(initial)
        assertEquals(initial, exercises.getById("exercise"))
        assertEquals(listOf(initial), exercises.getAll())
        assertEquals(listOf(initial), all.next())
        assertEquals(initial, selected.next())

        val updated = initial.copy(result = result.copy(simulated = true))
        exercises.upsert(updated)
        assertEquals(listOf(updated), all.next())
        assertEquals(updated, selected.next())
        assertEquals(updated, exercises.getById("exercise"))

        val withData = updated.copy(data = ExerciseData(createdAt = timestamp))
        exercises.upsert(withData)
        assertEquals(listOf(withData), all.next())
        assertEquals(withData, selected.next())

        val cleared = withData.copy(result = null)
        exercises.upsert(cleared)
        assertEquals(listOf(cleared), all.next())
        assertEquals(cleared, selected.next())
        assertEquals(cleared, exercises.getById("exercise"))
        assertEquals(listOf(cleared), exercises.getAll())
    }

    @Test
    fun shouldObserveExerciseDataTemplateAndDeviceChangesAndDeletion() = runBlocking {
        val device = Device("device", "Sensor", "1.0")
        insertDevice(device)
        val template = template("template", "first").copy(requiredDevices = listOf(device))
        templates.upsert(template)
        val all = exercises.observeAll().produceIn(observerScope)
        val selected = exercises.observeById("exercise").produceIn(observerScope)
        assertEquals(emptyList<Exercise>(), all.next())
        assertNull(selected.next())

        val initial = exercise("exercise", template)
        assertEquals(initial.id, exercises.upsert(initial))
        assertEquals(listOf(initial), all.next())
        assertEquals(initial, selected.next())

        val updated = initial.copy(data = ExerciseData(
            imuSamples = listOf(ImuData(
                deviceId = "device",
                controllerTimestampUs = 1,
                receptionTimestampUs = 2,
                refreshHz = 60,
                accelX = 0,
                accelY = 0,
                accelZ = 0,
                gyroX = 0,
                gyroY = 0,
                gyroZ = 0,
            )),
            chartSettings = ChartSettings("Time", "Acceleration"),
            createdAt = timestamp,
        ))
        exercises.upsert(updated)
        assertEquals(listOf(updated), all.next())
        assertEquals(updated, selected.next())

        val renamedTemplate = template.copy(name = "Renamed template")
        templates.upsert(renamedTemplate)
        val withRenamedTemplate = updated.copy(exerciseTemplate = renamedTemplate)
        assertEquals(listOf(withRenamedTemplate), all.next())
        assertEquals(withRenamedTemplate, selected.next())

        val renamedDevice = device.copy(name = "Renamed sensor")
        database.execute("UPDATE DEVICE SET name = ? WHERE id = ?", listOf(renamedDevice.name, device.id))
        val withRenamedDevice = updated.copy(exerciseTemplate = renamedTemplate.copy(requiredDevices = listOf(renamedDevice)))
        assertEquals(listOf(withRenamedDevice), all.next())
        assertEquals(withRenamedDevice, selected.next())

        val withoutDevices = renamedTemplate.copy(requiredDevices = emptyList())
        templates.upsert(withoutDevices)
        val withoutLinks = updated.copy(exerciseTemplate = withoutDevices)
        assertEquals(listOf(withoutLinks), all.next())
        assertEquals(withoutLinks, selected.next())

        val withoutData = withoutLinks.copy(data = null)
        exercises.upsert(withoutData)
        assertEquals(listOf(withoutData), all.next())
        assertEquals(withoutData, selected.next())

        exercises.deleteById(requireNotNull(initial.id))
        assertEquals(emptyList<Exercise>(), all.next())
        assertNull(selected.next())
    }

    @Test
    fun shouldFollowCurrentUserWithoutExposingCachedExercisesOfAnotherUser() = runBlocking {
        val firstTemplate = template("first-template", "first")
        templates.upsert(firstTemplate)
        val first = exercise("first-exercise", firstTemplate)
        exercises.upsert(first)
        auth.setUser("second")
        val secondTemplate = template("second-template", "second")
        templates.upsert(secondTemplate)
        val second = exercise("second-exercise", secondTemplate)
        exercises.upsert(second)
        auth.setUser("first")

        val all = exercises.observeAll().produceIn(observerScope)
        val selected = exercises.observeById(requireNotNull(first.id)).produceIn(observerScope)
        assertEquals(listOf(first), all.next())
        assertEquals(first, selected.next())

        auth.setUser(null)
        assertEquals(emptyList<Exercise>(), all.next())
        assertNull(selected.next())

        auth.setUser("second")
        assertEquals(listOf(second), all.next())
        assertFalse(exercises.getAll().contains(first))

        auth.setUser("first")
        assertEquals(listOf(first), all.next())
        assertEquals(first, selected.next())
    }

    @Test
    fun shouldObserveSharedTemplatesAndSwitchPrivateTemplatesWithCurrentUser() = runBlocking {
        val shared = template("shared", null)
        database.execute(
            "INSERT INTO EXERCISE_TEMPLATE (id, name, sequence_json, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
            listOf(shared.id, shared.name, "[]", timestamp.toEpochMilliseconds(), timestamp.toEpochMilliseconds()),
        )
        val first = template("first-template", "first")
        templates.upsert(first)
        auth.setUser("second")
        val second = template("second-template", "second")
        templates.upsert(second)
        auth.setUser("first")

        val all = templates.observeAvailable().produceIn(observerScope)
        val selected = templates.observeById(first.id).produceIn(observerScope)
        assertEquals(listOf(first, shared), all.next())
        assertEquals(first, selected.next())

        auth.setUser(null)
        assertEquals(listOf(shared), all.next())
        assertNull(selected.next())

        auth.setUser("second")
        assertEquals(listOf(second, shared), all.next())

        auth.setUser("first")
        assertEquals(listOf(first, shared), all.next())
        assertEquals(first, selected.next())
    }

    @Test
    fun shouldReturnGeneratedIdForOpeningSavedExercise() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val initial = exercise(null, template)

        val id = exercises.upsert(initial)

        assertTrue(id.isNotBlank())
        assertEquals(initial.copy(id = id), exercises.getById(id))
    }

    private suspend fun <T> ReceiveChannel<T>.next(): T = withTimeout(10_000) { receive() }

    private suspend fun insertDevice(device: Device) {
        database.execute("INSERT INTO DEVICE (id, name, firmware_version) VALUES (?, ?, ?)",
            listOf(device.id, device.name, device.firmwareVersion))
    }

    private fun template(id: String, userId: String?) = ExerciseTemplate(
        id = id,
        userId = userId,
        name = id,
        sequenceJson = if (userId == null) emptyList() else listOf(Stop(250)),
        createdAt = timestamp,
    )

    private fun exercise(id: String?, template: ExerciseTemplate) = Exercise(
        id = id,
        name = "Exercise",
        exerciseTemplate = template,
        status = Exercise.Status.CREATED,
        createdAt = timestamp,
    )

    private class TestAuthRepository : IAuthRepository {
        private val mutableUser = MutableStateFlow<AuthUser?>(AuthUser("first"))
        override val user: StateFlow<AuthUser?> = mutableUser.asStateFlow()
        override val state: StateFlow<AuthState> = MutableStateFlow(AuthState.NotAuthenticated())

        fun setUser(id: String?) {
            mutableUser.value = id?.let { AuthUser(it) }
        }

        override suspend fun signIn(email: String, password: String): Unit = error("Not used")
        override suspend fun signUp(email: String, password: String): SignUpOutcome = error("Not used")
        override suspend fun signOut(): Unit = error("Not used")
        override suspend fun sendPasswordReset(email: String): Unit = error("Not used")
    }
}
