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
import com.example.zpi_android.domain.device.DeviceFilter
import com.example.zpi_android.domain.device.IDeviceRepository
import com.example.zpi_android.domain.exercise.ChartSettings
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.exercise.ExerciseHistoryCounts
import com.example.zpi_android.domain.exercise.ExerciseHistoryItem
import com.example.zpi_android.domain.exercise.ExerciseHistoryPage
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.ExerciseTemplateFilter
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.Stop
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.pagination.Page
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
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds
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
                accelRangeRaw = 1,
                gyroRangeRaw = 2,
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

    @Test
    fun shouldSearchExercisesByIndividualAndCombinedFilters() = runBlocking {
        val template = template("template", "first")
        val otherTemplate = template("other-template", "first")
        templates.upsert(template)
        templates.upsert(otherTemplate)
        val created = exercise("created", template).copy(name = "Squat")
        val finished = exercise("finished", template).copy(
            name = "Weighted squat",
            status = Exercise.Status.FINISHED,
            createdAt = timestamp + 1.seconds,
            updatedAt = timestamp + 1.seconds,
        )
        val canceled = finished.copy(
            id = "canceled",
            status = Exercise.Status.CANCELED,
            createdAt = timestamp + 2.seconds,
            updatedAt = timestamp + 2.seconds,
        )
        val inProgress = finished.copy(
            id = "in-progress",
            name = "Bench press",
            exerciseTemplate = otherTemplate,
            status = Exercise.Status.IN_PROGRESS,
            createdAt = timestamp + 3.seconds,
            updatedAt = timestamp + 3.seconds,
        )
        listOf(created, finished, canceled, inProgress).forEach { exercises.upsert(it) }

        assertEquals(listOf(canceled, finished, created), exercises.search(ExerciseFilter(nameContains = "sQuAt")).items)
        assertEquals(listOf(canceled, created), exercises.search(ExerciseFilter(
            statuses = setOf(Exercise.Status.CREATED, Exercise.Status.CANCELED),
        )).items)
        assertEquals(listOf(canceled, finished, created), exercises.search(ExerciseFilter(templateId = template.id)).items)
        assertEquals(listOf(inProgress, canceled, finished), exercises.search(ExerciseFilter(createdFrom = finished.createdAt)).items)
        assertEquals(listOf(finished, created), exercises.search(ExerciseFilter(createdBefore = canceled.createdAt)).items)
        assertEquals(listOf(finished), exercises.search(ExerciseFilter(
            nameContains = "squat",
            statuses = setOf(Exercise.Status.FINISHED, Exercise.Status.IN_PROGRESS),
            templateId = template.id,
            createdFrom = finished.createdAt,
            createdBefore = canceled.createdAt,
        )).items)
        assertTrue(exercises.search(ExerciseFilter(
            createdFrom = timestamp,
            createdBefore = timestamp,
        )).items.isEmpty())
        assertTrue(exercises.search(ExerciseFilter(templateId = "missing")).items.isEmpty())
    }

    @Test
    fun shouldTreatSearchNameAsLiteralSubstring() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val literal = exercise("literal", template).copy(name = "100%_\\ squat")
        val other = exercise("other", template).copy(name = "100AB\\ squat")
        exercises.upsert(literal)
        exercises.upsert(other)

        assertEquals(listOf(literal), exercises.search(ExerciseFilter(nameContains = "%_\\")).items)
        assertEquals(exercises.getAll(), exercises.search(ExerciseFilter(nameContains = "")).items)
        assertTrue(exercises.search(ExerciseFilter(nameContains = "%' OR 1=1 --")).items.isEmpty())
    }

    @Test
    fun shouldPaginateWholeExercisesWithAllDevicesAndStableOrdering() = runBlocking {
        val devices = listOf(Device("a", "Left", "1.0"), Device("b", "Right", "1.0"))
        devices.forEach { insertDevice(it) }
        val template = template("template", "first").copy(requiredDevices = devices)
        templates.upsert(template)
        val expected = listOf("c", "b", "a").map { id ->
            exercise(id, template).copy(data = ExerciseData(createdAt = timestamp))
                .also { exercises.upsert(it) }
        }.sortedBy { it.id }

        assertEquals(expected, exercises.search().items)
        val firstPage = exercises.search(limit = 2)
        assertEquals(expected.take(2), firstPage.items)
        assertEquals(3L, firstPage.totalItems)
        assertEquals(2, firstPage.itemCount)
        assertEquals(1L, firstPage.pageNumber)
        assertEquals(2L, firstPage.totalPages)
        assertEquals(1L, firstPage.remainingItems)
        assertEquals(1L, firstPage.remainingPages)
        assertTrue(firstPage.hasNext)
        assertFalse(firstPage.hasPrevious)
        assertEquals(listOf(expected[1]), exercises.search(limit = 1, offset = 1).items)
        val lastPage = exercises.search(limit = 2, offset = 2)
        assertEquals(listOf(expected[2]), lastPage.items)
        assertEquals(3L, lastPage.totalItems)
        assertEquals(2L, lastPage.pageNumber)
        assertEquals(0L, lastPage.remainingItems)
        assertEquals(0L, lastPage.remainingPages)
        assertFalse(lastPage.hasNext)
        assertTrue(lastPage.hasPrevious)
        val beyondEnd = exercises.search(limit = 2, offset = 3)
        assertTrue(beyondEnd.items.isEmpty())
        assertEquals(3L, beyondEnd.totalItems)
        assertEquals(2L, beyondEnd.totalPages)
        assertEquals(0L, beyondEnd.remainingItems)
        assertTrue(exercises.search(offset = Int.MAX_VALUE).items.isEmpty())
        exercises.upsert(expected[0].copy(status = Exercise.Status.CANCELED))
        val filteredPage = exercises.search(
            ExerciseFilter(statuses = setOf(Exercise.Status.CREATED)), limit = 1, offset = 1,
        )
        assertEquals(listOf(expected[2]), filteredPage.items)
        assertEquals(2L, filteredPage.totalItems)
    }

    @Test
    fun shouldObserveFilteredPageMembershipAndRelatedDataChanges() = runBlocking {
        val device = Device("device", "Sensor", "1.0")
        insertDevice(device)
        val template = template("template", "first").copy(requiredDevices = listOf(device))
        templates.upsert(template)
        val first = exercise("a", template)
        val second = exercise("b", template)
        exercises.upsert(first)
        exercises.upsert(second)
        val page = exercises.observeSearch(
            ExerciseFilter(statuses = setOf(Exercise.Status.CREATED)), limit = 1, offset = 1,
        ).produceIn(observerScope)
        assertEquals(Page(listOf(second), 1, 1, 2), page.next())

        val renamedDevice = device.copy(name = "Renamed sensor")
        database.execute("UPDATE DEVICE SET name = ? WHERE id = ?", listOf(renamedDevice.name, device.id))
        val updatedTemplate = template.copy(requiredDevices = listOf(renamedDevice))
        val updated = second.copy(exerciseTemplate = updatedTemplate, data = ExerciseData(createdAt = timestamp))
        assertEquals(listOf(second.copy(exerciseTemplate = updatedTemplate)), page.next().items)
        exercises.upsert(updated)
        assertEquals(listOf(updated), page.next().items)

        exercises.upsert(first.copy(status = Exercise.Status.CANCELED))
        assertEquals(emptyList<Exercise>(), page.next().items)
        exercises.upsert(first)
        assertEquals(listOf(updated), page.next().items)
        exercises.deleteById(requireNotNull(first.id))
        assertEquals(emptyList<Exercise>(), page.next().items)
        exercises.upsert(first)
        assertEquals(listOf(updated), page.next().items)
        database.execute("UPDATE EXERCISE SET deleted_at = ? WHERE id = ?", listOf(1L, second.id))
        assertEquals(emptyList<Exercise>(), page.next().items)
    }

    @Test
    fun shouldRestrictSearchToCurrentUserAndActiveExercisesAndTemplates() = runBlocking {
        val firstTemplate = template("first-template", "first")
        templates.upsert(firstTemplate)
        val first = exercise("first-exercise", firstTemplate)
        exercises.upsert(first)
        auth.setUser("second")
        val secondTemplate = template("second-template", "second")
        templates.upsert(secondTemplate)
        val second = exercise("second-exercise", secondTemplate)
        exercises.upsert(second)
        val page = exercises.observeSearch(limit = 1).produceIn(observerScope)
        assertEquals(Page(listOf(second), 1, 0, 1), page.next())
        assertEquals(listOf(second), exercises.search(limit = 1).items)
        assertTrue(exercises.search(ExerciseFilter(templateId = firstTemplate.id)).items.isEmpty())

        auth.setUser(null)
        assertEquals(Page(emptyList<Exercise>(), 1, 0, 0), page.next())
        assertEquals(0L, exercises.search().totalItems)
        auth.setUser("first")
        assertEquals(listOf(first), page.next().items)
        assertEquals(listOf(first), exercises.search().items)
        database.execute("UPDATE EXERCISE_TEMPLATE SET deleted_at = ? WHERE id = ?", listOf(1L, firstTemplate.id))
        assertEquals(emptyList<Exercise>(), page.next().items)
        assertTrue(exercises.search().items.isEmpty())
        auth.setUser("second")
        assertEquals(listOf(second), page.next().items)
        database.execute("UPDATE EXERCISE SET deleted_at = ? WHERE id = ?", listOf(1L, second.id))
        assertEquals(emptyList<Exercise>(), page.next().items)
        assertTrue(exercises.search().items.isEmpty())
    }

    @Test
    fun shouldRejectInvalidSearchArgumentsEvenWhenSignedOut() {
        auth.setUser(null)
        listOf(0, -1).forEach { limit ->
            assertThrows(IllegalArgumentException::class.java) { runBlocking { exercises.search(limit = limit) } }
            assertThrows(IllegalArgumentException::class.java) { exercises.observeSearch(limit = limit) }
        }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { exercises.search(offset = -1) } }
        assertThrows(IllegalArgumentException::class.java) { exercises.observeSearch(offset = -1) }
        val invalidDates = ExerciseFilter(createdFrom = timestamp + 1.seconds, createdBefore = timestamp)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { exercises.search(invalidDates) } }
        assertThrows(IllegalArgumentException::class.java) { exercises.observeSearch(invalidDates) }
    }

    @Test
    fun shouldObserveExerciseTotalsWhenOnlyResultsOutsideThePageChange() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val first = exercise("a", template)
        exercises.upsert(first)
        val filter = ExerciseFilter(statuses = setOf(Exercise.Status.CREATED))
        val visible = exercises.observeSearch(filter, limit = 1).produceIn(observerScope)
        val beyondEnd = exercises.observeSearch(filter, limit = 1, offset = 10).produceIn(observerScope)
        assertEquals(Page(listOf(first), 1, 0, 1), visible.next())
        assertEquals(Page(emptyList<Exercise>(), 1, 10, 1), beyondEnd.next())

        val second = exercise("b", template)
        exercises.upsert(second)
        assertEquals(Page(listOf(first), 1, 0, 2), visible.next())
        assertEquals(Page(emptyList<Exercise>(), 1, 10, 2), beyondEnd.next())
        exercises.upsert(second.copy(status = Exercise.Status.CANCELED))
        assertEquals(Page(listOf(first), 1, 0, 1), visible.next())
        assertEquals(Page(emptyList<Exercise>(), 1, 10, 1), beyondEnd.next())
    }

    @Test
    fun shouldObserveHistoryOfRecordedAndFinishedExercisesWithoutLoadingData() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val recorded = exercise("recorded", template).copy(
            status = Exercise.Status.IN_PROGRESS,
            result = result(template, sets = 1),
            data = ExerciseData(createdAt = timestamp),
        )
        val finished = exercise("finished", template).copy(
            status = Exercise.Status.FINISHED,
            createdAt = timestamp + 1.seconds,
            updatedAt = timestamp + 1.seconds,
        )
        val finishedWithoutSets = finished.copy(id = "finished-without-sets", result = result(template, sets = 0))
        val inProgressWithoutSets = recorded.copy(id = "in-progress-without-sets", result = null)
        val created = recorded.copy(id = "created", status = Exercise.Status.CREATED)
        val canceled = recorded.copy(id = "canceled", status = Exercise.Status.CANCELED)
        listOf(recorded, finished, finishedWithoutSets, inProgressWithoutSets, created, canceled)
            .forEach { exercises.upsert(it) }

        val history = exercises.observeHistoryItems().produceIn(observerScope)
        assertEquals(listOf(finished.historyItem(), recorded.historyItem()), history.next())

        val withSet = finishedWithoutSets.copy(result = result(template, sets = 2))
        exercises.upsert(withSet)
        assertEquals(listOf(finished, withSet, recorded).map { it.historyItem() }, history.next())

        exercises.deleteById(requireNotNull(recorded.id))
        assertEquals(listOf(finished, withSet).map { it.historyItem() }, history.next())
    }

    @Test
    fun shouldPageHistoryByNameIgnoringCaseAndPolishDiacritics() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val names = listOf("Przysiad ze sztangą", "Martwy ciąg", "Wyciskanie leżąc", "100%_ ŁAWKA")
        val expected = names.mapIndexed { index, name ->
            exercise("exercise-$index", template).copy(
                name = name,
                status = Exercise.Status.FINISHED,
                createdAt = timestamp + index.seconds,
                updatedAt = timestamp + index.seconds,
            ).also { exercises.upsert(it) }.historyItem()
        }.reversed()

        val firstPage = exercises.observeHistoryPage(limit = 2).produceIn(observerScope)
        assertEquals(ExerciseHistoryPage(expected.take(2), hasMore = true), firstPage.next())
        val lastPage = exercises.observeHistoryPage(limit = 2, offset = 2).produceIn(observerScope)
        assertEquals(ExerciseHistoryPage(expected.drop(2), hasMore = false), lastPage.next())

        suspend fun matching(query: String) = exercises.observeHistoryPage(limit = 10, nameQuery = query)
            .produceIn(observerScope).next().items.map { it.name }
        assertEquals(listOf("Martwy ciąg"), matching("CIAG"))
        assertEquals(listOf("Wyciskanie leżąc"), matching("  leżąc "))
        assertEquals(listOf("Przysiad ze sztangą"), matching("sztanga"))
        assertEquals(listOf("100%_ ŁAWKA"), matching("%_ ławka"))
        assertEquals(names.reversed(), matching(""))
        assertTrue(matching("%' OR 1=1 --").isEmpty())
    }

    @Test
    fun shouldObserveHistoryCountsForCurrentUser() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val older = exercise("older", template).copy(status = Exercise.Status.FINISHED)
        val thisWeek = older.copy(id = "this-week", createdAt = timestamp + 1.seconds, updatedAt = timestamp + 1.seconds)
        val notStarted = thisWeek.copy(id = "not-started", status = Exercise.Status.CREATED)
        listOf(older, thisWeek, notStarted).forEach { exercises.upsert(it) }

        val counts = exercises.observeHistoryCounts(timestamp + 1.seconds).produceIn(observerScope)
        assertEquals(ExerciseHistoryCounts(total = 2, thisWeek = 1), counts.next())

        exercises.upsert(notStarted.copy(status = Exercise.Status.IN_PROGRESS, result = result(template, sets = 1)))
        assertEquals(ExerciseHistoryCounts(total = 3, thisWeek = 2), counts.next())

        auth.setUser(null)
        assertEquals(ExerciseHistoryCounts(total = 0, thisWeek = 0), counts.next())
        auth.setUser("first")
        assertEquals(ExerciseHistoryCounts(total = 3, thisWeek = 2), counts.next())
        auth.setUser("second")
        assertEquals(ExerciseHistoryCounts(total = 0, thisWeek = 0), counts.next())
        val history = exercises.observeHistoryItems().produceIn(observerScope)
        assertEquals(emptyList<ExerciseHistoryItem>(), history.next())
    }

    @Test
    fun shouldRejectInvalidHistoryPaginationEvenWhenSignedOut() {
        auth.setUser(null)
        listOf(0, -1).forEach { limit ->
            assertThrows(IllegalArgumentException::class.java) { exercises.observeHistoryPage(limit = limit) }
        }
        assertThrows(IllegalArgumentException::class.java) { exercises.observeHistoryPage(limit = 1, offset = -1) }
    }

    @Test
    fun shouldSearchDevicesWithCombinedFiltersAndPaginationMetadata() = runBlocking {
        val first = Device("a", "Alpha sensor", "1.0")
        val second = Device("b", "Beta sensor", "2.0")
        val third = Device("c", "Beta sensor", "1.0")
        val deleted = Device("deleted", "Alpha hidden", "1.0")
        listOf(third, second, first, deleted).forEach { insertDevice(it) }
        database.execute("UPDATE DEVICE SET deleted_at = ? WHERE id = ?", listOf(1L, deleted.id))

        val firstPage = devices.search(limit = 2)
        assertEquals(listOf(first, second), firstPage.items)
        assertEquals(3L, firstPage.totalItems)
        assertEquals(2L, firstPage.totalPages)
        assertEquals(1L, firstPage.remainingItems)
        assertEquals(1L, firstPage.remainingPages)
        assertTrue(firstPage.hasNext)
        assertFalse(firstPage.hasPrevious)
        assertEquals(Page(listOf(third), 2, 2, 3), devices.search(limit = 2, offset = 2))
        assertEquals(Page(emptyList<Device>(), 2, 4, 3), devices.search(limit = 2, offset = 4))
        assertEquals(listOf(first, second, third), devices.search().items)
        assertEquals(listOf(second, third), devices.search(DeviceFilter(nameContains = "bEtA")).items)
        assertEquals(listOf(first, third), devices.search(DeviceFilter(firmwareVersion = "1.0")).items)
        assertEquals(Page(listOf(third), 1, 0, 1), devices.search(
            DeviceFilter(nameContains = "beta", firmwareVersion = "1.0"), limit = 1,
        ))
        assertEquals(Page(emptyList<Device>(), 20, 0, 0), devices.search(DeviceFilter(firmwareVersion = "1")))
    }

    @Test
    fun shouldTreatDeviceFilterValuesAsLiteralParameters() = runBlocking {
        val literal = Device("literal", "100%_\\ sensor", "1.0")
        val other = Device("other", "100AB\\ sensor", "2.0")
        insertDevice(literal)
        insertDevice(other)

        assertEquals(Page(listOf(literal), 20, 0, 1), devices.search(DeviceFilter(nameContains = "%_\\")))
        assertEquals(devices.getAll(), devices.search(DeviceFilter(nameContains = "")).items)
        assertEquals(0L, devices.search(DeviceFilter(nameContains = "%' OR 1=1 --")).totalItems)
        assertEquals(0L, devices.search(DeviceFilter(firmwareVersion = "' OR 1=1 --")).totalItems)
    }

    @Test
    fun shouldObserveDevicePageAndTotalsWhenMatchesChangeOutsideThePage() = runBlocking {
        val first = Device("a", "Alpha sensor", "1.0")
        insertDevice(first)
        val filter = DeviceFilter(nameContains = "sensor", firmwareVersion = "1.0")
        val visible = devices.observeSearch(filter, limit = 1).produceIn(observerScope)
        val beyondEnd = devices.observeSearch(filter, limit = 1, offset = 10).produceIn(observerScope)
        assertEquals(Page(listOf(first), 1, 0, 1), visible.next())
        assertEquals(Page(emptyList<Device>(), 1, 10, 1), beyondEnd.next())

        val second = Device("b", "Beta sensor", "1.0")
        insertDevice(second)
        assertEquals(Page(listOf(first), 1, 0, 2), visible.next())
        assertEquals(Page(emptyList<Device>(), 1, 10, 2), beyondEnd.next())
        database.execute("UPDATE DEVICE SET firmware_version = ? WHERE id = ?", listOf("2.0", second.id))
        assertEquals(Page(listOf(first), 1, 0, 1), visible.next())
        assertEquals(Page(emptyList<Device>(), 1, 10, 1), beyondEnd.next())
        database.execute("UPDATE DEVICE SET firmware_version = ? WHERE id = ?", listOf("2.0", first.id))
        assertEquals(Page(emptyList<Device>(), 1, 0, 0), visible.next())
        assertEquals(Page(emptyList<Device>(), 1, 10, 0), beyondEnd.next())
        database.execute("UPDATE DEVICE SET firmware_version = ? WHERE id = ?", listOf("1.0", second.id))
        assertEquals(Page(listOf(second), 1, 0, 1), visible.next())
        assertEquals(Page(emptyList<Device>(), 1, 10, 1), beyondEnd.next())
        database.execute("UPDATE DEVICE SET deleted_at = ? WHERE id = ?", listOf(1L, second.id))
        assertEquals(Page(emptyList<Device>(), 1, 0, 0), visible.next())
        assertEquals(Page(emptyList<Device>(), 1, 10, 0), beyondEnd.next())
    }

    @Test
    fun shouldRejectInvalidDeviceSearchPagination() {
        listOf(0, -1).forEach { limit ->
            assertThrows(IllegalArgumentException::class.java) { runBlocking { devices.search(limit = limit) } }
            assertThrows(IllegalArgumentException::class.java) { devices.observeSearch(limit = limit) }
        }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { devices.search(offset = -1) } }
        assertThrows(IllegalArgumentException::class.java) { devices.observeSearch(offset = -1) }
    }

    @Test
    fun shouldSearchTemplatesByNameVersionAndRequiredDeviceSubsets() = runBlocking {
        val a = Device("a", "Left", "1.0")
        val b = Device("b", "Right", "1.0")
        val c = Device("c", "Other", "1.0")
        listOf(a, b, c).forEach { insertDevice(it) }
        val noDevices = template("a-none", "first").copy(name = "Squat")
        val onlyA = template("b-one", "first").copy(
            name = "Squat A", minAppVersion = 2, requiredDevices = listOf(a),
        )
        val both = template("c-two", "first").copy(
            name = "Weighted squat", minAppVersion = 3, requiredDevices = listOf(a, b),
        )
        val outside = template("d-outside", "first").copy(
            name = "Squat C", minAppVersion = 3, requiredDevices = listOf(a, c),
        )
        val tooNew = template("e-new", "first").copy(
            name = "Squat new", minAppVersion = 4, requiredDevices = listOf(a),
        )
        val bench = template("f-bench", "first").copy(
            name = "Bench", minAppVersion = 2, requiredDevices = listOf(b),
        )
        val all = listOf(noDevices, onlyA, both, outside, tooNew, bench)
        all.forEach { templates.upsert(it) }

        assertEquals(all, templates.search().items)
        assertEquals(listOf(noDevices, onlyA, bench), templates.search(ExerciseTemplateFilter(appVersion = 2)).items)
        assertEquals(listOf(noDevices, onlyA, both, tooNew, bench), templates.search(ExerciseTemplateFilter(
            availableDeviceIds = setOf(a.id, b.id),
        )).items)
        assertEquals(listOf(noDevices, onlyA, tooNew), templates.search(ExerciseTemplateFilter(
            availableDeviceIds = setOf(a.id),
        )).items)
        assertEquals(listOf(noDevices), templates.search(ExerciseTemplateFilter(availableDeviceIds = emptySet())).items)
        assertEquals(listOf(noDevices), templates.search(ExerciseTemplateFilter(availableDeviceIds = setOf("unknown"))).items)

        val combined = ExerciseTemplateFilter(
            nameContains = "sQuAt", appVersion = 3, availableDeviceIds = setOf(a.id, b.id),
        )
        val firstPage = templates.search(combined, limit = 2)
        assertEquals(Page(listOf(noDevices, onlyA), 2, 0, 3), firstPage)
        assertEquals(2L, firstPage.totalPages)
        assertEquals(1L, firstPage.remainingItems)
        assertEquals(1L, firstPage.remainingPages)
        assertEquals(Page(listOf(both), 2, 2, 3), templates.search(combined, limit = 2, offset = 2))
        assertEquals(Page(emptyList<ExerciseTemplate>(), 2, 4, 3), templates.search(combined, limit = 2, offset = 4))
        assertEquals(0L, templates.search(combined.copy(nameContains = "missing")).totalItems)
    }

    @Test
    fun shouldTreatTemplateNameAndDeviceIdsAsLiteralParameters() = runBlocking {
        val device = Device("device", "Sensor", "1.0")
        insertDevice(device)
        val literal = template("literal", "first").copy(name = "100%_\\ Squat", requiredDevices = listOf(device))
        val other = template("other", "first").copy(name = "100AB\\ Squat")
        templates.upsert(literal)
        templates.upsert(other)

        assertEquals(Page(listOf(literal), 20, 0, 1), templates.search(ExerciseTemplateFilter(nameContains = "%_\\")))
        assertEquals(templates.getAvailable(), templates.search(ExerciseTemplateFilter(nameContains = "")).items)
        assertEquals(0L, templates.search(ExerciseTemplateFilter(nameContains = "%' OR 1=1 --")).totalItems)
        assertEquals(Page(listOf(other), 20, 0, 1), templates.search(ExerciseTemplateFilter(
            availableDeviceIds = setOf("device') OR 1=1 --"),
        )))
    }

    @Test
    fun shouldObserveTemplateMatchesAndTotalsWhenRequirementsChange() = runBlocking {
        val a = Device("a", "Left", "1.0")
        val b = Device("b", "Right", "1.0")
        listOf(a, b).forEach { insertDevice(it) }
        val first = template("a-template", "first").copy(
            name = "Squat", minAppVersion = 2, requiredDevices = listOf(a),
        )
        val second = template("b-template", "first").copy(
            name = "Squat", minAppVersion = 2, requiredDevices = listOf(a, b),
        )
        templates.upsert(first)
        templates.upsert(second)
        val filter = ExerciseTemplateFilter(nameContains = "squat", appVersion = 2, availableDeviceIds = setOf(a.id))
        val visible = templates.observeSearch(filter, limit = 1).produceIn(observerScope)
        val beyondEnd = templates.observeSearch(filter, limit = 1, offset = 10).produceIn(observerScope)
        assertEquals(Page(listOf(first), 1, 0, 1), visible.next())
        assertEquals(Page(emptyList<ExerciseTemplate>(), 1, 10, 1), beyondEnd.next())

        templates.upsert(second.copy(requiredDevices = listOf(a)))
        assertEquals(Page(listOf(first), 1, 0, 2), visible.next())
        assertEquals(Page(emptyList<ExerciseTemplate>(), 1, 10, 2), beyondEnd.next())
        templates.upsert(second)
        assertEquals(Page(listOf(first), 1, 0, 1), visible.next())
        assertEquals(Page(emptyList<ExerciseTemplate>(), 1, 10, 1), beyondEnd.next())
        database.execute("UPDATE DEVICE SET deleted_at = ? WHERE id = ?", listOf(1L, b.id))
        assertEquals(Page(listOf(first), 1, 0, 2), visible.next())
        assertEquals(Page(emptyList<ExerciseTemplate>(), 1, 10, 2), beyondEnd.next())

        templates.upsert(second.copy(requiredDevices = listOf(a), minAppVersion = 3))
        assertEquals(Page(listOf(first), 1, 0, 1), visible.next())
        assertEquals(Page(emptyList<ExerciseTemplate>(), 1, 10, 1), beyondEnd.next())
        templates.upsert(second.copy(requiredDevices = listOf(a)))
        assertEquals(Page(listOf(first), 1, 0, 2), visible.next())
        assertEquals(Page(emptyList<ExerciseTemplate>(), 1, 10, 2), beyondEnd.next())

        val renamed = a.copy(name = "Renamed sensor")
        database.execute("UPDATE DEVICE SET name = ? WHERE id = ?", listOf(renamed.name, a.id))
        assertEquals(Page(listOf(first.copy(requiredDevices = listOf(renamed))), 1, 0, 2), visible.next())
        val noDevices = templates.observeSearch(filter.copy(availableDeviceIds = emptySet()), limit = 1)
            .produceIn(observerScope)
        assertEquals(Page(emptyList<ExerciseTemplate>(), 1, 0, 0), noDevices.next())
        database.execute("UPDATE DEVICE SET deleted_at = ? WHERE id = ?", listOf(1L, a.id))
        val withoutDevices = first.copy(requiredDevices = emptyList())
        assertEquals(Page(listOf(withoutDevices), 1, 0, 2), visible.next())
        assertEquals(Page(listOf(withoutDevices), 1, 0, 2), noDevices.next())
    }

    @Test
    fun shouldSearchSharedAndCurrentUserTemplatesAndHideDeletedTemplates() = runBlocking {
        val first = template("a-first", "first")
        templates.upsert(first)
        auth.setUser("second")
        val second = template("b-second", "second")
        templates.upsert(second)
        val shared = template("z-shared", null)
        val deleted = template("deleted", null)
        listOf(shared, deleted).forEach { insertSharedTemplate(it) }
        database.execute("UPDATE EXERCISE_TEMPLATE SET deleted_at = ? WHERE id = ?", listOf(1L, deleted.id))
        auth.setUser("first")
        val filter = ExerciseTemplateFilter(appVersion = 2, availableDeviceIds = emptySet())
        val visible = templates.observeSearch(filter, limit = 1).produceIn(observerScope)
        assertEquals(Page(listOf(first), 1, 0, 2), visible.next())
        assertEquals(listOf(first, shared), templates.search(filter).items)

        auth.setUser(null)
        assertEquals(Page(listOf(shared), 1, 0, 1), visible.next())
        assertEquals(Page(listOf(shared), 20, 0, 1), templates.search(filter))
        auth.setUser("second")
        assertEquals(Page(listOf(second), 1, 0, 2), visible.next())
        assertEquals(listOf(second, shared), templates.search(filter).items)
        database.execute("UPDATE EXERCISE_TEMPLATE SET deleted_at = ? WHERE id = ?", listOf(1L, shared.id))
        assertEquals(Page(listOf(second), 1, 0, 1), visible.next())
        database.execute("UPDATE EXERCISE_TEMPLATE SET deleted_at = ? WHERE id = ?", listOf(1L, second.id))
        assertEquals(Page(emptyList<ExerciseTemplate>(), 1, 0, 0), visible.next())
        assertEquals(0L, templates.search(filter).totalItems)
    }

    @Test
    fun shouldRejectInvalidTemplateSearchPagination() {
        auth.setUser(null)
        listOf(0, -1).forEach { limit ->
            assertThrows(IllegalArgumentException::class.java) { runBlocking { templates.search(limit = limit) } }
            assertThrows(IllegalArgumentException::class.java) { templates.observeSearch(limit = limit) }
        }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { templates.search(offset = -1) } }
        assertThrows(IllegalArgumentException::class.java) { templates.observeSearch(offset = -1) }
    }

    private suspend fun <T> ReceiveChannel<T>.next(): T = withTimeout(10_000) { receive() }

    private suspend fun insertDevice(device: Device) {
        database.execute("INSERT INTO DEVICE (id, name, firmware_version) VALUES (?, ?, ?)",
            listOf(device.id, device.name, device.firmwareVersion))
    }

    private suspend fun insertSharedTemplate(template: ExerciseTemplate) {
        database.execute(
            "INSERT INTO EXERCISE_TEMPLATE (id, name, sequence_json, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
            listOf(template.id, template.name, "[]", template.createdAt.toEpochMilliseconds(), template.updatedAt.toEpochMilliseconds()),
        )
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

    private fun result(template: ExerciseTemplate, sets: Int) = ExerciseResult(
        template = TemplateSnapshot(template.id, template.name, TrackingSettingsStep(), emptyList()),
        startedAtEpochMs = timestamp.toEpochMilliseconds(),
        sets = List(sets) { index ->
            SetRecord(setNumber = index + 1, startedAtEpochMs = timestamp.toEpochMilliseconds(), durationMs = 1_000)
        },
    )

    private fun Exercise.historyItem() = ExerciseHistoryItem(
        id = requireNotNull(id),
        name = name,
        templateId = exerciseTemplate.id,
        startedAt = createdAt,
        status = status,
        result = result,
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
