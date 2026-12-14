package com.example.zpi_android.data.powersync

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.zpi_android.data.powersync.device.PowerSyncDeviceRepository
import com.example.zpi_android.data.powersync.exercise.PowerSyncExerciseDataRepository
import com.example.zpi_android.data.powersync.exercise.PowerSyncExerciseRepository
import com.example.zpi_android.data.powersync.exercise.PowerSyncExerciseTemplateRepository
import com.example.zpi_android.domain.auth.AuthState
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.auth.SignUpOutcome
import com.example.zpi_android.domain.common.FilterExpression.And
import com.example.zpi_android.domain.common.FilterExpression.Or
import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.common.PageRequest
import com.example.zpi_android.domain.common.Sortable
import com.example.zpi_android.domain.common.not
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.device.DeviceFilter
import com.example.zpi_android.domain.device.DeviceFilter.FirmwareVersionIs
import com.example.zpi_android.domain.device.IDeviceRepository
import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.ChartSettings
import com.example.zpi_android.domain.exercise.ChartValues
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.exercise.ExerciseFilter.CountedSets
import com.example.zpi_android.domain.exercise.ExerciseFilter.CreatedAt
import com.example.zpi_android.domain.exercise.ExerciseFilter.EndedAt
import com.example.zpi_android.domain.exercise.ExerciseFilter.StartedAt
import com.example.zpi_android.domain.exercise.ExerciseFilter.Status
import com.example.zpi_android.domain.exercise.ExerciseFilter.TemplateIs
import com.example.zpi_android.ui.history.ExerciseHistory
import com.example.zpi_android.ui.history.ExerciseHistoryCounts
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.ExerciseTemplateFilter
import com.example.zpi_android.domain.exercise.ExerciseTemplateFilter.RequiredDevicesAvailable
import com.example.zpi_android.domain.exercise.ExerciseTemplateFilter.SupportsAppVersion
import com.example.zpi_android.domain.exercise.IExerciseDataRepository
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.SetCharts
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.Stop
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.powersync.PowerSyncDatabase
import com.powersync.db.getString
import com.powersync.db.getLong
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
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
    private lateinit var exerciseData: IExerciseDataRepository
    private val timestamp = Instant.fromEpochMilliseconds(1_700_000_000_000)

    @Before
    fun setUp() {
        database = PowerSyncDatabase.inMemory(ZpiSchema, databaseScope)
        devices = PowerSyncDeviceRepository(database)
        templates = PowerSyncExerciseTemplateRepository(database, auth)
        exercises = PowerSyncExerciseRepository(database, auth)
        exerciseData = PowerSyncExerciseDataRepository(database, auth)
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

        val data = ExerciseData(id = "data", exerciseId = "exercise", createdAt = timestamp)
        exercises.upsert(updated)
        exerciseData.upsert(data)
        assertEquals(data, exerciseData.getByExerciseId("exercise"))

        val cleared = updated.copy(result = null)
        exercises.upsert(cleared)
        assertEquals(listOf(cleared), all.next())
        assertEquals(cleared, selected.next())
        assertEquals(cleared, exercises.getById("exercise"))
        assertEquals(listOf(cleared), exercises.getAll())
        assertEquals(data, exerciseData.getByExerciseId("exercise"))
    }

    @Test
    fun shouldKeepExerciseSeparateFromTemplateAndDeviceChangesAndObserveDeletion() = runBlocking {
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

        val data = ExerciseData(
            id = "data",
            exerciseId = "exercise",
            charts = ExerciseCharts(
                sets = listOf(
                    SetCharts(
                        setNumber = 1,
                        acceleration = ChartData(
                            timesMs = listOf(0, 20),
                            series = listOf(ChartValues(ChartKeys.COMBINED, listOf(0f, 1f))),
                        ),
                    ),
                ),
            ),
            chartSettings = ChartSettings("Time", "Acceleration"),
            createdAt = timestamp,
        )
        val updated = initial.copy(name = "Updated exercise")
        exercises.upsert(updated)
        exerciseData.upsert(data)
        assertEquals(listOf(updated), all.next())
        assertEquals(updated, selected.next())
        assertEquals(data, exerciseData.getByExerciseId("exercise"))

        val renamedTemplate = template.copy(name = "Renamed template")
        templates.upsert(renamedTemplate)
        assertEquals(renamedTemplate, templates.getById(template.id))
        assertEquals(updated, exercises.getById("exercise"))

        val renamedDevice = device.copy(name = "Renamed sensor")
        database.execute("UPDATE DEVICE SET name = ? WHERE id = ?", listOf(renamedDevice.name, device.id))
        assertEquals(renamedTemplate.copy(requiredDevices = listOf(renamedDevice)), templates.getById(template.id))
        assertEquals(updated, exercises.getById("exercise"))

        val withoutDevices = renamedTemplate.copy(requiredDevices = emptyList())
        templates.upsert(withoutDevices)
        assertEquals(withoutDevices, templates.getById(template.id))
        assertEquals(updated, exercises.getById("exercise"))

        exerciseData.delete(exercises.upsert(updated))
        assertNull(exerciseData.getByExerciseId("exercise"))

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
        assertTrue(exercises.getAll().none { it.id == first.id })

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
            startedAt = timestamp + 1.seconds,
            updatedAt = timestamp + 1.seconds,
        )
        val canceled = finished.copy(
            id = "canceled",
            status = Exercise.Status.CANCELED,
            createdAt = timestamp + 2.seconds,
            startedAt = timestamp + 2.seconds,
            updatedAt = timestamp + 2.seconds,
        )
        val inProgress = finished.copy(
            id = "in-progress",
            name = "Bench press",
            templateId = otherTemplate.id,
            status = Exercise.Status.IN_PROGRESS,
            createdAt = timestamp + 3.seconds,
            startedAt = timestamp + 3.seconds,
            updatedAt = timestamp + 3.seconds,
        )
        listOf(created, finished, canceled, inProgress).forEach { exercises.upsert(it) }

        val squat = ExerciseFilter(ExerciseFilter.NameLike("%sQuAt%"))
        assertEquals(listOf(canceled, finished, created), exercises.search(squat).items)
        val createdOrCanceled = ExerciseFilter(Or(Status(Exercise.Status.CREATED), Status(Exercise.Status.CANCELED)))
        assertEquals(listOf(canceled, created), exercises.search(createdOrCanceled).items)
        assertEquals(listOf(canceled, finished, created), exercises.search(ExerciseFilter(TemplateIs(template.id))).items)
        assertEquals(
            listOf(inProgress, canceled, finished),
            exercises.search(ExerciseFilter(CreatedAt(from = finished.createdAt))).items,
        )
        assertEquals(listOf(finished, created), exercises.search(ExerciseFilter(CreatedAt(before = canceled.createdAt))).items)
        val filter = ExerciseFilter(
            where = And(
                ExerciseFilter.NameLike("%squat%"),
                Or(Status(Exercise.Status.FINISHED), Status(Exercise.Status.IN_PROGRESS)),
                TemplateIs(template.id),
                CreatedAt(from = finished.createdAt, before = canceled.createdAt),
            ),
        )
        assertEquals(listOf(finished), exercises.search(filter).items)
        assertTrue(exercises.search(ExerciseFilter(CreatedAt(from = timestamp, before = timestamp))).items.isEmpty())
        assertTrue(exercises.search(ExerciseFilter(TemplateIs("missing"))).items.isEmpty())
    }

    @Test
    fun shouldPersistExerciseSnapshotAndSessionDatesIndependently() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val saved = exercise("exercise", template).copy(
            name = "Captured name",
            status = Exercise.Status.FINISHED,
            result = result(template, sets = 1),
            countedSets = 1,
            startedAt = timestamp + 10.seconds,
            endedAt = timestamp + 20.seconds,
        )

        exercises.upsert(saved)

        assertEquals(saved, exercises.getById("exercise"))
        assertEquals(listOf(saved), exercises.getAll())
        assertEquals(listOf(saved), exercises.get(listOf("exercise")))
        assertEquals(listOf(saved), exercises.search().items)
        templates.upsert(template.copy(name = "Renamed template"))
        assertEquals(saved, exercises.getById("exercise"))

        val updated = saved.copy(name = "Updated snapshot", startedAt = timestamp + 12.seconds,
            endedAt = timestamp + 25.seconds)
        exercises.upsert(updated)
        assertEquals(updated, exercises.getById("exercise"))
        val failure = runCatching {
            exercises.upsert(updated.copy(name = "Must not be saved", endedAt = updated.startedAt - 1.seconds))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals(updated, exercises.getById("exercise"))

        val zeroDuration = updated.copy(endedAt = updated.startedAt)
        exercises.upsert(zeroDuration)
        assertEquals(zeroDuration, exercises.getById("exercise"))
        val withoutEnd = zeroDuration.copy(endedAt = null)
        exercises.upsert(withoutEnd)
        assertEquals(withoutEnd, exercises.getById("exercise"))
    }

    @Test
    fun shouldSearchExercisesBySnapshotAndSessionDateRanges() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val first = exercise("first", template).copy(name = "Alpha first", status = Exercise.Status.FINISHED,
            startedAt = timestamp + 10.seconds, endedAt = timestamp + 15.seconds)
        val second = exercise("second", template).copy(name = "ALPHA second", status = Exercise.Status.FINISHED,
            startedAt = timestamp + 20.seconds, endedAt = timestamp + 25.seconds)
        val open = exercise("open", template).copy(name = "Beta", startedAt = timestamp + 30.seconds)
        val last = exercise("last", template).copy(name = "Alpha last", status = Exercise.Status.FINISHED,
            startedAt = timestamp + 40.seconds, endedAt = timestamp + 50.seconds)
        listOf(first, second, open, last).forEach { exercises.upsert(it) }

        assertEquals(listOf(last, second, first), exercises.search(ExerciseFilter(ExerciseFilter.NameLike("%alpha%"))).items)
        assertEquals(listOf(last, open, second), exercises.search(ExerciseFilter(StartedAt(from = second.startedAt))).items)
        assertEquals(listOf(second, first), exercises.search(ExerciseFilter(StartedAt(before = open.startedAt))).items)
        val startedInRange = ExerciseFilter(StartedAt(from = second.startedAt, before = last.startedAt))
        assertEquals(listOf(open, second), exercises.search(startedInRange).items)
        assertEquals(listOf(last, second), exercises.search(ExerciseFilter(EndedAt(from = second.endedAt))).items)
        assertEquals(listOf(first), exercises.search(ExerciseFilter(EndedAt(before = second.endedAt))).items)
        val endedInRange = ExerciseFilter(EndedAt(from = first.endedAt, before = second.endedAt))
        assertEquals(listOf(first), exercises.search(endedInRange).items)
        val emptyStartRange = ExerciseFilter(StartedAt(from = second.startedAt, before = second.startedAt))
        val emptyEndRange = ExerciseFilter(EndedAt(from = second.endedAt, before = second.endedAt))
        assertTrue(exercises.search(emptyStartRange).items.isEmpty())
        assertTrue(exercises.search(emptyEndRange).items.isEmpty())
        val combined = ExerciseFilter(
            where = And(
                ExerciseFilter.NameLike("%alpha%"),
                Status(Exercise.Status.FINISHED),
                TemplateIs(template.id),
                StartedAt(from = second.startedAt, before = last.startedAt),
                EndedAt(from = second.endedAt, before = last.endedAt),
            ),
        )
        assertEquals(listOf(second), exercises.search(combined).items)
        assertEquals(
            Page(listOf(second), 1, 1, 2),
            exercises.search(ExerciseFilter(EndedAt(from = second.endedAt)), PageRequest(limit = 1, offset = 1)),
        )

        val outsideEndRange = ExerciseFilter(
            where = And(
                !EndedAt(from = second.endedAt, before = last.endedAt),
                Or(ExerciseFilter.NameLike("%alpha%"), ExerciseFilter.NameLike("Beta")),
            ),
        )
        val request = PageRequest(limit = 2, offset = 1)
        val expected = Page(listOf(open, first), 2, 1, 3)
        assertEquals(expected, exercises.search(outsideEndRange, request))
        assertEquals(expected, exercises.observeSearch(outsideEndRange, request).first())

        val missingEnd = ExerciseFilter(EndedAt())
        val missingEndPage = Page(listOf(open), 20, 0, 1)
        assertEquals(missingEndPage, exercises.search(missingEnd))
        assertEquals(missingEndPage, exercises.observeSearch(missingEnd).first())
        assertEquals(listOf(last, second, first), exercises.search(ExerciseFilter(!EndedAt())).items)
        assertTrue(exercises.search(ExerciseFilter(CreatedAt())).items.isEmpty())
        assertTrue(exercises.search(ExerciseFilter(StartedAt())).items.isEmpty())
    }

    @Test
    fun shouldObserveSearchWhenSnapshotAndSessionDatesCrossFilterBounds() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val initial = exercise("exercise", template).copy(name = "Snapshot",
            startedAt = timestamp + 1.seconds, endedAt = timestamp + 2.seconds)
        exercises.upsert(initial)
        val filter = ExerciseFilter(
            where = And(
                ExerciseFilter.NameLike("%snapshot%"),
                StartedAt(from = timestamp + 10.seconds, before = timestamp + 20.seconds),
                EndedAt(from = timestamp + 12.seconds, before = timestamp + 30.seconds),
            ),
        )
        val page = exercises.observeSearch(filter).produceIn(observerScope)
        assertEquals(Page(emptyList<Exercise>(), 20, 0, 0), page.next())

        val matching = initial.copy(startedAt = timestamp + 10.seconds, endedAt = timestamp + 12.seconds)
        exercises.upsert(matching)
        assertEquals(Page(listOf(matching), 20, 0, 1), page.next())
        exercises.upsert(matching.copy(endedAt = timestamp + 30.seconds))
        assertEquals(Page(emptyList<Exercise>(), 20, 0, 0), page.next())
        exercises.upsert(matching)
        assertEquals(Page(listOf(matching), 20, 0, 1), page.next())
        exercises.upsert(matching.copy(endedAt = null))
        assertEquals(Page(emptyList<Exercise>(), 20, 0, 0), page.next())
        exercises.upsert(matching.copy(startedAt = timestamp + 20.seconds, endedAt = timestamp + 25.seconds))
        assertTrue(exercises.search(filter).items.isEmpty())
        exercises.upsert(matching)
        assertEquals(Page(listOf(matching), 20, 0, 1), page.next())
        exercises.upsert(matching.copy(name = "Other name"))
        assertEquals(Page(emptyList<Exercise>(), 20, 0, 0), page.next())
    }

    @Test
    fun shouldSearchExerciseNamePatternsAndBindParameters() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val literal = exercise("literal", template).copy(name = "100%_\\ squat")
        val other = exercise("other", template).copy(name = "100AB\\ squat")
        exercises.upsert(literal)
        exercises.upsert(other)

        assertEquals(listOf(literal), exercises.search(ExerciseFilter(ExerciseFilter.NameLike("%\\%\\_\\\\%"))).items)
        assertEquals(exercises.getAll(), exercises.search(ExerciseFilter(ExerciseFilter.NameLike("%%"))).items)
        assertTrue(exercises.search(ExerciseFilter(ExerciseFilter.NameLike("%%' OR 1=1 --%"))).items.isEmpty())
    }

    @Test
    fun shouldFindLiteralSpacingAndNonPolishAccents() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val names = listOf("Bench  press", "Développé couché", "DÉVELOPPÉ COUCHÉ", "Przysiad ze sztangą", "Singleword")
        names.forEachIndexed { index, name -> exercises.upsert(exercise("exercise-$index", template).copy(name = name)) }

        names.forEachIndexed { index, name ->
            val page = exercises.search(ExerciseFilter(ExerciseFilter.NameLike(name)))
            assertEquals(listOf("exercise-$index"), page.items.map { it.id })
        }
        assertEquals(listOf("exercise-0", "exercise-1", "exercise-2", "exercise-3"),
            exercises.search(ExerciseFilter(ExerciseFilter.NameLike("% %"))).items.map { it.id })
        assertEquals(listOf("exercise-3"), exercises.search(ExerciseFilter(ExerciseFilter.NameLike("%SZTANGA%"))).items.map { it.id })
    }

    @Test
    fun shouldPaginateWholeExercisesWithAllDevicesAndStableOrdering() = runBlocking {
        val devices = listOf(Device("a", "Left", "1.0"), Device("b", "Right", "1.0"))
        devices.forEach { insertDevice(it) }
        val template = template("template", "first").copy(requiredDevices = devices)
        templates.upsert(template)
        val expected = listOf("c", "b", "a").map { id ->
            exercise(id, template).also {
                exercises.upsert(it)
                exerciseData.upsert(ExerciseData(id = "data-$id", exerciseId = id, createdAt = timestamp))
            }
        }.sortedBy { it.id }

        assertEquals(expected, exercises.search().items)
        val firstPage = exercises.search(pageRequest = PageRequest(limit = 2))
        assertEquals(expected.take(2), firstPage.items)
        assertEquals(3L, firstPage.totalItems)
        assertEquals(2, firstPage.itemCount)
        assertEquals(1L, firstPage.pageNumber)
        assertEquals(2L, firstPage.totalPages)
        assertEquals(1L, firstPage.remainingItems)
        assertEquals(1L, firstPage.remainingPages)
        assertTrue(firstPage.hasNext)
        assertFalse(firstPage.hasPrevious)
        assertEquals(listOf(expected[1]), exercises.search(pageRequest = PageRequest(limit = 1, offset = 1)).items)
        val lastPage = exercises.search(pageRequest = PageRequest(limit = 2, offset = 2))
        assertEquals(listOf(expected[2]), lastPage.items)
        assertEquals(3L, lastPage.totalItems)
        assertEquals(2L, lastPage.pageNumber)
        assertEquals(0L, lastPage.remainingItems)
        assertEquals(0L, lastPage.remainingPages)
        assertFalse(lastPage.hasNext)
        assertTrue(lastPage.hasPrevious)
        val beyondEnd = exercises.search(pageRequest = PageRequest(limit = 2, offset = 3))
        assertTrue(beyondEnd.items.isEmpty())
        assertEquals(3L, beyondEnd.totalItems)
        assertEquals(2L, beyondEnd.totalPages)
        assertEquals(0L, beyondEnd.remainingItems)
        assertTrue(exercises.search(pageRequest = PageRequest(offset = Int.MAX_VALUE)).items.isEmpty())
        exercises.upsert(expected[0].copy(status = Exercise.Status.CANCELED))
        val filteredPage = exercises.search(
            ExerciseFilter(Status(Exercise.Status.CREATED)), PageRequest(limit = 1, offset = 1),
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
            ExerciseFilter(Status(Exercise.Status.CREATED)), PageRequest(limit = 1, offset = 1),
        ).produceIn(observerScope)
        assertEquals(Page(listOf(second), 1, 1, 2), page.next())

        val renamedDevice = device.copy(name = "Renamed sensor")
        database.execute("UPDATE DEVICE SET name = ? WHERE id = ?", listOf(renamedDevice.name, device.id))
        val updatedTemplate = template.copy(requiredDevices = listOf(renamedDevice))
        val updated = second.copy(name = "Updated exercise", templateId = updatedTemplate.id)
        assertEquals(updatedTemplate, templates.getById(template.id))
        exercises.upsert(updated)
        exerciseData.upsert(ExerciseData(id = "data", exerciseId = "b", createdAt = timestamp))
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
        val filter = ExerciseFilter(Or(TemplateIs(firstTemplate.id), TemplateIs(secondTemplate.id)))
        val page = exercises.observeSearch(filter, PageRequest(limit = 1)).produceIn(observerScope)
        assertEquals(Page(listOf(second), 1, 0, 1), page.next())
        assertEquals(listOf(second), exercises.search(pageRequest = PageRequest(limit = 1)).items)
        assertTrue(exercises.search(ExerciseFilter(TemplateIs(firstTemplate.id))).items.isEmpty())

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
    fun shouldRejectInvalidSearchArguments() {
        listOf(0, -1).forEach { limit ->
            assertThrows(IllegalArgumentException::class.java) { PageRequest(limit = limit) }
        }
        assertThrows(IllegalArgumentException::class.java) { PageRequest(offset = -1) }
        val from = timestamp + 1.seconds
        assertThrows(IllegalArgumentException::class.java) { CreatedAt(from, before = timestamp) }
        assertThrows(IllegalArgumentException::class.java) { StartedAt(from, before = timestamp) }
        assertThrows(IllegalArgumentException::class.java) { EndedAt(from, before = timestamp) }
        assertThrows(IllegalArgumentException::class.java) { ExerciseTemplateFilter.CreatedAt(from, before = timestamp) }
        assertThrows(IllegalArgumentException::class.java) { ExerciseTemplateFilter.UpdatedAt(from, before = timestamp) }
        assertThrows(IllegalArgumentException::class.java) { CountedSets(min = -1) }
        assertThrows(IllegalArgumentException::class.java) { CountedSets(max = -1) }
        assertThrows(IllegalArgumentException::class.java) { CountedSets(min = 2, max = 1) }
    }

    @Test
    fun shouldObserveExerciseTotalsWhenOnlyResultsOutsideThePageChange() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val first = exercise("a", template)
        exercises.upsert(first)
        val filter = ExerciseFilter(Status(Exercise.Status.CREATED))
        val visible = exercises.observeSearch(filter, PageRequest(limit = 1)).produceIn(observerScope)
        val beyondEnd = exercises.observeSearch(filter, PageRequest(limit = 1, offset = 10)).produceIn(observerScope)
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
            countedSets = 1,
        )
        val finished = exercise("finished", template).copy(
            status = Exercise.Status.FINISHED,
            result = result(template, sets = 1),
            countedSets = 1,
            createdAt = timestamp + 1.seconds,
            startedAt = timestamp + 1.seconds,
            updatedAt = timestamp + 1.seconds,
        )
        val finishedWithoutSets = finished.copy(id = "finished-without-sets", result = result(template, sets = 0), countedSets = 0)
        val inProgressWithoutSets = recorded.copy(id = "in-progress-without-sets", result = null, countedSets = 0)
        val created = recorded.copy(id = "created", status = Exercise.Status.CREATED)
        val canceled = recorded.copy(id = "canceled", status = Exercise.Status.CANCELED)
        listOf(recorded, finished, finishedWithoutSets, inProgressWithoutSets, created, canceled)
            .forEach { exercises.upsert(it) }
        exercises.upsert(recorded)
        exerciseData.upsert(ExerciseData(id = "data", exerciseId = "recorded", createdAt = timestamp))

        database.execute("UPDATE DATA SET charts = ? WHERE exercise_id = ?", listOf("invalid JSON", recorded.id))
        val history = ExerciseHistory(exercises).observePage(limit = 20, nameQuery = "")
            .map { it.items }.produceIn(observerScope)
        val initial = history.next()
        assertEquals(listOf(finished.id, recorded.id), initial.map { it.id })
        assertTrue(runCatching { exerciseData.getByExerciseId(requireNotNull(recorded.id)) }.isFailure)

        val withSet = finishedWithoutSets.copy(result = result(template, sets = 2), countedSets = 2)
        exercises.upsert(withSet)
        assertEquals(listOf(finished.id, withSet.id, recorded.id), history.next().map { it.id })

        exercises.deleteById(requireNotNull(recorded.id))
        assertEquals(listOf(finished.id, withSet.id), history.next().map { it.id })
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
                result = result(template, sets = 1),
                countedSets = 1,
                createdAt = timestamp + index.seconds,
                startedAt = timestamp + index.seconds,
                updatedAt = timestamp + index.seconds,
            ).also { exercises.upsert(it) }
        }.reversed()

        val firstPage = ExerciseHistory(exercises).observePage(limit = 2, nameQuery = "").produceIn(observerScope)
        assertEquals(Page(expected.take(2), 2, 0, 4), firstPage.next())
        val lastPage = ExerciseHistory(exercises).observePage(limit = 2, offset = 2, nameQuery = "").produceIn(observerScope)
        assertEquals(Page(expected.drop(2), 2, 2, 4), lastPage.next())

        suspend fun matching(query: String) = ExerciseHistory(exercises).observePage(limit = 10, nameQuery = query)
            .produceIn(observerScope).next().items.map { it.name }
        assertEquals(listOf("Martwy ciąg"), matching("CIAG"))
        assertEquals(listOf("Wyciskanie leżąc"), matching("  leżąc "))
        assertEquals(listOf("Przysiad ze sztangą"), matching("sztanga"))
        assertEquals(listOf("100%_ ŁAWKA"), matching("%_ ławka"))
        assertEquals(names.reversed(), matching(""))
        assertTrue(matching("%' OR 1=1 --").isEmpty())
    }

    @Test
    fun shouldKeepRecordedCanceledExercisesInStatisticsButOutsideHistoryPages() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val saved = exercise("exercise", template).copy(status = Exercise.Status.CANCELED, result = result(template, sets = 1), countedSets = 1)
        exercises.upsert(saved)
        val history = ExerciseHistory(exercises)

        assertEquals(listOf(saved.id), history.observeAll().first().map { it.id })
        assertTrue(history.observePage(limit = 10, nameQuery = "").first().items.isEmpty())
    }

    @Test
    fun shouldObserveHistoryCountsForCurrentUser() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val older = exercise("older", template).copy(status = Exercise.Status.FINISHED, result = result(template, sets = 1), countedSets = 1)
        val thisWeek = older.copy(id = "this-week", startedAt = timestamp + 1.seconds, createdAt = timestamp + 1.seconds, updatedAt = timestamp + 1.seconds)
        val notStarted = thisWeek.copy(id = "not-started", status = Exercise.Status.CREATED, result = null, countedSets = 0)
        listOf(older, thisWeek, notStarted).forEach { exercises.upsert(it) }

        val counts = ExerciseHistory(exercises).observeCounts((timestamp + 1.seconds).toEpochMilliseconds())
            .produceIn(observerScope)
        suspend fun expectCounts(total: Int, thisWeek: Int) = withTimeout(10_000) {
            val expected = ExerciseHistoryCounts(total, thisWeek)
            var actual = counts.receive()
            // The two generic searches can emit separately before their counts settle.
            while (actual != expected) actual = counts.receive()
            assertEquals(expected, actual)
        }
        expectCounts(total = 2, thisWeek = 1)

        exercises.upsert(notStarted.copy(status = Exercise.Status.IN_PROGRESS, result = result(template, sets = 1)))
        expectCounts(total = 3, thisWeek = 2)

        auth.setUser(null)
        expectCounts(total = 0, thisWeek = 0)
        auth.setUser("first")
        expectCounts(total = 3, thisWeek = 2)
        auth.setUser("second")
        expectCounts(total = 0, thisWeek = 0)
        val history = ExerciseHistory(exercises).observePage(limit = 20, nameQuery = "").produceIn(observerScope)
        assertTrue(history.next().items.isEmpty())
    }

    @Test
    fun shouldUpsertAndDeleteDataWithoutChangingExercise() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val id = exercises.upsert(exercise(null, template))
        val savedExercise = requireNotNull(exercises.getById(id))
        val data = ExerciseData(id = "data", exerciseId = id, createdAt = timestamp)
        suspend fun dataId() = database.getOptional("SELECT id FROM DATA WHERE exercise_id = ?", listOf(id)) {
            it.getString("id")
        }

        exerciseData.upsert(data)
        val originalDataId = requireNotNull(dataId())
        assertEquals(data, exerciseData.getByExerciseId(id))
        assertEquals(data, exerciseData.getById(data.id))
        exerciseData.upsert(data)
        assertEquals(data, exerciseData.getByExerciseId(id))
        assertEquals(originalDataId, dataId())

        val updated = data.copy(chartSettings = ChartSettings("Time", "Acceleration"), updatedAt = timestamp + 1.seconds)
        exerciseData.upsert(updated)
        assertEquals(updated, exerciseData.getByExerciseId(id))
        assertEquals(originalDataId, dataId())
        assertEquals(savedExercise, exercises.getById(id))

        exerciseData.delete(id)
        exerciseData.delete(id)
        assertNull(exerciseData.getByExerciseId(id))
        assertNull(dataId())
        exerciseData.upsert(updated)
        assertEquals(updated, exerciseData.getByExerciseId(id))
        assertEquals(originalDataId, dataId())
        assertEquals(savedExercise, exercises.getById(id))
    }

    @Test
    fun shouldRejectDataWritesWhenSignedOutOrExerciseIsForeignOrMissing() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        exercises.upsert(exercise("exercise", template))
        exercises.upsert(exercise("without-data", template))
        val data = ExerciseData(id = "data", exerciseId = "exercise", createdAt = timestamp)
        exerciseData.upsert(data)
        val changed = data.copy(chartSettings = ChartSettings("Time", "Acceleration"))

        for (userId in listOf("second", null)) {
            auth.setUser(userId)
            assertDataWritesRejected("exercise", changed)
            assertDataWritesRejected("without-data", changed)
        }
        auth.setUser("first")
        assertDataWritesRejected("missing", changed)
        assertEquals(data, exerciseData.getByExerciseId("exercise"))
        assertNull(exerciseData.getByExerciseId("without-data"))
    }

    @Test
    fun shouldRejectDataWritesForDeletedExerciseOrUnavailableTemplate() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        exercises.upsert(exercise("exercise", template))
        val data = ExerciseData(id = "data", exerciseId = "exercise", createdAt = timestamp)
        exerciseData.upsert(data)
        val changed = data.copy(chartSettings = ChartSettings("Time", "Acceleration"))

        database.execute("UPDATE EXERCISE SET deleted_at = ? WHERE id = ?", listOf(1L, "exercise"))
        assertDataWritesRejected("exercise", changed)
        database.execute("UPDATE EXERCISE SET deleted_at = NULL WHERE id = ?", listOf("exercise"))
        assertEquals(data, exerciseData.getByExerciseId("exercise"))

        database.execute("UPDATE EXERCISE_TEMPLATE SET deleted_at = ? WHERE id = ?", listOf(1L, template.id))
        assertDataWritesRejected("exercise", changed)
        database.execute("UPDATE EXERCISE_TEMPLATE SET deleted_at = NULL WHERE id = ?", listOf(template.id))
        assertEquals(data, exerciseData.getByExerciseId("exercise"))

        database.execute("UPDATE EXERCISE_TEMPLATE SET user_id = ? WHERE id = ?", listOf("second", template.id))
        assertDataWritesRejected("exercise", changed)
        database.execute("UPDATE EXERCISE_TEMPLATE SET user_id = NULL WHERE id = ?", listOf(template.id))
        assertDataWritesRejected("exercise", changed)
        database.execute("DELETE FROM EXERCISE_TEMPLATE WHERE id = ?", listOf(template.id))
        assertDataWritesRejected("exercise", changed)
        templates.upsert(template)
        assertEquals(data, exerciseData.getByExerciseId("exercise"))
    }

    @Test
    fun shouldReadLatestDataWithoutChangingExerciseMetadata() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val data = ExerciseData(id = "data", exerciseId = "exercise", createdAt = timestamp)
        val saved = exercise("exercise", template)
        exercises.upsert(saved)
        exerciseData.upsert(data)
        assertEquals(data, exerciseData.getByExerciseId("exercise"))
        val settings = ChartSettings("Time", "Acceleration")

        database.execute("UPDATE DATA SET chart_settings = ? WHERE exercise_id = ?",
            listOf(Json.encodeToString(settings), "exercise"))

        assertEquals(data.copy(chartSettings = settings), exerciseData.getByExerciseId("exercise"))
        assertEquals(saved, exercises.getById("exercise"))
        assertEquals(listOf(saved), exercises.getAll())
        assertEquals(listOf(saved), exercises.search().items)
    }

    @Test
    fun shouldLoadDataOnDemandAndRetryAfterReadFailure() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val data = ExerciseData(id = "data", exerciseId = "exercise", createdAt = timestamp)
        val saved = exercise("exercise", template)
        exercises.upsert(saved)
        exerciseData.upsert(data)
        assertEquals(data, exerciseData.getByExerciseId("exercise"))

        database.execute("UPDATE DATA SET charts = ? WHERE exercise_id = ?", listOf("invalid JSON", saved.id))
        assertEquals(saved, exercises.getById("exercise"))
        assertEquals(listOf(saved), exercises.getAll())
        assertEquals(listOf(saved), exercises.search().items)
        assertTrue(runCatching { exerciseData.getByExerciseId("exercise") }.isFailure)

        database.execute("UPDATE DATA SET charts = ? WHERE exercise_id = ?", listOf("{}", saved.id))
        assertEquals(data, exerciseData.getByExerciseId("exercise"))
    }

    @Test
    fun shouldKeepDataWhenOnlyResultChanges() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val data = ExerciseData(id = "data", exerciseId = "exercise", createdAt = timestamp)
        val saved = exercise("exercise", template)
        exercises.upsert(saved)
        exerciseData.upsert(data)
        val updatedResult = result(template, sets = 1)

        exercises.updateResult("exercise", updatedResult)

        assertEquals(updatedResult, exercises.getById("exercise")?.result)
        assertEquals(data, exerciseData.getByExerciseId("exercise"))
    }

    @Test
    fun shouldAdvanceDataTimestampWhenContentsChangeAndCallerReusesItsUpdateTime() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val data = ExerciseData(id = "data", exerciseId = "exercise", createdAt = timestamp)
        val saved = exercise("exercise", template)
        exercises.upsert(saved)
        exerciseData.upsert(data)
        val set = SetCharts(
            setNumber = 1,
            velocity = ChartData(
                timesMs = listOf(0, 700),
                series = listOf(ChartValues(ChartKeys.VELOCITY, listOf(0f, 0.5f))),
            ),
        )
        val changed = data.copy(charts = data.charts.withSet(set))

        exercises.upsert(saved)
        exerciseData.upsert(changed)

        val reloaded = requireNotNull(exerciseData.getByExerciseId("exercise"))
        assertEquals(changed.copy(updatedAt = reloaded.updatedAt), reloaded)
        assertTrue(reloaded.updatedAt > data.updatedAt)
        exercises.upsert(saved)
        exerciseData.upsert(changed)
        assertEquals(reloaded, exerciseData.getByExerciseId("exercise"))
    }

    @Test
    fun shouldPreserveDataOnMetadataUpdatesAndRejectInvalidDataChanges() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val data = ExerciseData(id = "data", exerciseId = "exercise", createdAt = timestamp)
        exercises.upsert(exercise("exercise", template))
        exerciseData.upsert(data)
        val loaded = requireNotNull(exercises.getById("exercise"))
        val renamed = loaded.copy(name = "Renamed")

        exercises.upsert(renamed)

        assertEquals(renamed, exercises.getById("exercise"))
        assertEquals(data, exerciseData.getByExerciseId("exercise"))
        val failure = runCatching {
            exerciseData.upsert(data.copy(updatedAt = timestamp - 1.seconds))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals(renamed, exercises.getById("exercise"))
        assertEquals(data, exerciseData.getByExerciseId("exercise"))

        database.execute("UPDATE DATA SET charts = ? WHERE exercise_id = ?", listOf("invalid JSON", loaded.id))
        val updated = renamed.copy(description = "Changed without reading DATA")
        exercises.upsert(updated)
        assertEquals(updated, exercises.getById("exercise"))
        assertTrue(runCatching { exerciseData.getByExerciseId("exercise") }.isFailure)
    }

    @Test
    fun shouldRestrictDataToCurrentExerciseOwner() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val data = ExerciseData(id = "data", exerciseId = "exercise", createdAt = timestamp)
        exercises.upsert(exercise("exercise", template))
        exerciseData.upsert(data)
        assertEquals(data, exerciseData.getByExerciseId("exercise"))

        auth.setUser("second")
        assertNull(exerciseData.getByExerciseId("exercise"))
        auth.setUser(null)
        assertNull(exerciseData.getByExerciseId("exercise"))
        auth.setUser("first")
        assertEquals(data, exerciseData.getByExerciseId("exercise"))
    }

    @Test
    fun shouldReturnNullForMissingDataAndDeleteDataSeparately() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val saved = exercise("exercise", template)
        exercises.upsert(saved)
        assertNull(exerciseData.getByExerciseId("missing"))
        assertNull(exerciseData.getByExerciseId("exercise"))
        val data = ExerciseData(id = "data", exerciseId = "exercise", createdAt = timestamp)
        exercises.upsert(saved)
        exerciseData.upsert(data)
        assertEquals(data, exerciseData.getByExerciseId("exercise"))

        exerciseData.delete(exercises.upsert(saved))

        assertNull(exerciseData.getByExerciseId("exercise"))
        assertEquals(saved, exercises.getById("exercise"))
        exercises.upsert(saved)
        exerciseData.upsert(data)
        exercises.deleteById("exercise")
        assertNull(exerciseData.getByExerciseId("exercise"))
    }

    @Test
    fun shouldHideDataOfSoftDeletedExerciseAndTemplate() = runBlocking {
        val firstTemplate = template("first-template", "first")
        val secondTemplate = template("second-template", "first")
        templates.upsert(firstTemplate)
        templates.upsert(secondTemplate)
        val firstData = ExerciseData(id = "first-data", exerciseId = "first", createdAt = timestamp)
        val secondData = firstData.copy(id = "second-data", exerciseId = "second")
        exercises.upsert(exercise("first", firstTemplate))
        exerciseData.upsert(firstData)
        exercises.upsert(exercise("second", secondTemplate))
        exerciseData.upsert(secondData)
        assertEquals(firstData, exerciseData.getByExerciseId("first"))
        assertEquals(secondData, exerciseData.getByExerciseId("second"))

        database.execute("UPDATE EXERCISE SET deleted_at = ? WHERE id = ?", listOf(1L, "first"))
        database.execute("UPDATE EXERCISE_TEMPLATE SET deleted_at = ? WHERE id = ?", listOf(1L, secondTemplate.id))

        assertNull(exerciseData.getByExerciseId("first"))
        assertNull(exerciseData.getByExerciseId("second"))
        assertNull(exerciseData.getById(firstData.id))
        assertNull(exerciseData.getById(secondData.id))
    }

    @Test
    fun shouldGetExercisesInBatchesInRequestedOrderAndRespectAccess() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val first = exercise("first", template)
        val second = exercise("second", template)
        val deleted = exercise("deleted", template)
        listOf(first, second, deleted).forEach { exercises.upsert(it) }
        database.execute("UPDATE EXERCISE SET deleted_at = ? WHERE id = ?", listOf(1L, deleted.id))
        auth.setUser("second")
        val foreignTemplate = template("foreign-template", "second")
        templates.upsert(foreignTemplate)
        val foreign = exercise("foreign", foreignTemplate)
        exercises.upsert(foreign)
        auth.setUser("first")

        assertEquals(emptyList<Exercise>(), exercises.get(emptyList()))
        assertEquals(listOf(second, first), exercises.get(listOf("second", "missing", "first", "second", "foreign", "deleted")))
        val ids = listOf("second") + List(1_000) { "missing-$it" } + "first"
        assertEquals(listOf(second, first), exercises.get(ids))
        auth.setUser(null)
        assertTrue(exercises.get(listOf("first", "foreign")).isEmpty())
        auth.setUser("second")
        assertEquals(listOf(foreign), exercises.get(listOf("first", "foreign")))
    }

    @Test
    fun shouldGetTemplatesInBatchesWithAllDevicesAndRespectAccess() = runBlocking {
        val devices = listOf(Device("a", "Left", "1.0"), Device("b", "Right", "1.0"))
        devices.forEach { insertDevice(it) }
        val owned = template("owned", "first").copy(requiredDevices = devices)
        val shared = template("shared", "first")
        val deleted = template("deleted", "first")
        listOf(owned, shared, deleted).forEach { templates.upsert(it) }
        database.execute("UPDATE EXERCISE_TEMPLATE SET user_id = NULL WHERE id = ?", listOf(shared.id))
        database.execute("UPDATE EXERCISE_TEMPLATE SET deleted_at = ? WHERE id = ?", listOf(1L, deleted.id))
        val availableShared = shared.copy(userId = null)
        auth.setUser("second")
        val foreign = template("foreign", "second")
        templates.upsert(foreign)
        auth.setUser("first")

        assertEquals(emptyList<ExerciseTemplate>(), templates.get(emptyList()))
        assertEquals(listOf(availableShared, owned), templates.get(listOf("shared", "missing", "owned", "shared", "foreign", "deleted")))
        val ids = listOf("shared") + List(1_000) { "missing-$it" } + "owned"
        assertEquals(listOf(availableShared, owned), templates.get(ids))
        auth.setUser(null)
        assertEquals(listOf(availableShared), templates.get(listOf("owned", "shared", "foreign")))
        auth.setUser("second")
        assertEquals(listOf(foreign, availableShared), templates.get(listOf("owned", "foreign", "shared")))
    }

    @Test
    fun shouldGetDataInBatchesInRequestedExerciseOrderAndRespectAccess() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val firstData = ExerciseData(id = "first-data", exerciseId = "first", chartSettings = ChartSettings("Time", "Acceleration"), createdAt = timestamp)
        val secondData = ExerciseData(id = "second-data", exerciseId = "second", createdAt = timestamp + 1.seconds)
        exercises.upsert(exercise("first", template))
        exerciseData.upsert(firstData)
        exercises.upsert(exercise("second", template))
        exerciseData.upsert(secondData)
        exercises.upsert(exercise("without-data", template))
        exercises.upsert(exercise("deleted", template))
        exerciseData.upsert(firstData.copy(id = "deleted-data", exerciseId = "deleted"))
        database.execute("UPDATE EXERCISE SET deleted_at = ? WHERE id = ?", listOf(1L, "deleted"))
        auth.setUser("second")
        val foreignTemplate = template("foreign-template", "second")
        templates.upsert(foreignTemplate)
        exercises.upsert(exercise("foreign", foreignTemplate))
        val foreignData = firstData.copy(id = "foreign-data", exerciseId = "foreign")
        exerciseData.upsert(foreignData)
        auth.setUser("first")
        val expected = listOf(secondData, firstData)

        assertEquals(emptyList<ExerciseData>(), exerciseData.get(emptyList()))
        assertEquals(expected, exerciseData.get(listOf("second", "without-data", "first", "second", "foreign", "deleted", "missing")))
        val ids = listOf("second") + List(1_000) { "missing-$it" } + "first"
        assertEquals(expected, exerciseData.get(ids))
        auth.setUser(null)
        assertTrue(exerciseData.get(listOf("first", "foreign")).isEmpty())
        auth.setUser("second")
        assertEquals(listOf(foreignData), exerciseData.get(listOf("first", "foreign")))
    }

    @Test
    fun shouldSearchDevicesWithCombinedFiltersAndPaginationMetadata() = runBlocking {
        val first = Device("a", "Alpha sensor", "1.0")
        val second = Device("b", "Beta sensor", "2.0")
        val third = Device("c", "Beta sensor", "1.0")
        val deleted = Device("deleted", "Alpha hidden", "1.0")
        listOf(third, second, first, deleted).forEach { insertDevice(it) }
        database.execute("UPDATE DEVICE SET deleted_at = ? WHERE id = ?", listOf(1L, deleted.id))

        val firstPage = devices.search(pageRequest = PageRequest(limit = 2))
        assertEquals(listOf(first, second), firstPage.items)
        assertEquals(3L, firstPage.totalItems)
        assertEquals(2L, firstPage.totalPages)
        assertEquals(1L, firstPage.remainingItems)
        assertEquals(1L, firstPage.remainingPages)
        assertTrue(firstPage.hasNext)
        assertFalse(firstPage.hasPrevious)
        assertEquals(Page(listOf(third), 2, 2, 3), devices.search(pageRequest = PageRequest(limit = 2, offset = 2)))
        assertEquals(Page(emptyList<Device>(), 2, 4, 3), devices.search(pageRequest = PageRequest(limit = 2, offset = 4)))
        assertEquals(listOf(first, second, third), devices.search().items)
        assertEquals(listOf(second, third), devices.search(DeviceFilter(DeviceFilter.NameLike("%bEtA%"))).items)
        assertEquals(listOf(first, third), devices.search(DeviceFilter(FirmwareVersionIs("1.0"))).items)
        assertEquals(Page(listOf(third), 1, 0, 1), devices.search(
            DeviceFilter(And(DeviceFilter.NameLike("%beta%"), FirmwareVersionIs("1.0"))), PageRequest(limit = 1),
        ))
        assertEquals(Page(emptyList<Device>(), 20, 0, 0), devices.search(DeviceFilter(FirmwareVersionIs("1"))))
    }

    @Test
    fun shouldTreatDeviceFilterValuesAsLiteralParameters() = runBlocking {
        val literal = Device("literal", "100%_\\ sensor", "1.0")
        val other = Device("other", "100AB\\ sensor", "2.0")
        insertDevice(literal)
        insertDevice(other)

        assertEquals(Page(listOf(literal), 20, 0, 1), devices.search(DeviceFilter(DeviceFilter.NameLike("%\\%\\_\\\\%"))))
        assertEquals(devices.getAll(), devices.search(DeviceFilter(DeviceFilter.NameLike("%%"))).items)
        assertEquals(0L, devices.search(DeviceFilter(DeviceFilter.NameLike("%%' OR 1=1 --%"))).totalItems)
        assertEquals(0L, devices.search(DeviceFilter(FirmwareVersionIs("' OR 1=1 --"))).totalItems)
    }

    @Test
    fun shouldObserveDevicePageAndTotalsWhenMatchesChangeOutsideThePage() = runBlocking {
        val first = Device("a", "Alpha sensor", "1.0")
        insertDevice(first)
        val filter = DeviceFilter(And(DeviceFilter.NameLike("%sensor%"), FirmwareVersionIs("1.0")))
        val visible = devices.observeSearch(filter, PageRequest(limit = 1)).produceIn(observerScope)
        val beyondEnd = devices.observeSearch(filter, PageRequest(limit = 1, offset = 10)).produceIn(observerScope)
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
    fun shouldHandleEmptyAndNegatedFilterGroups() = runBlocking {
        val device = Device("device", "Sensor", "1.0")
        insertDevice(device)

        val and = And<DeviceFilter.Condition>()
        val or = Or<DeviceFilter.Condition>()
        assertEquals(listOf(device), devices.search(DeviceFilter(and)).items)
        assertEquals(0L, devices.search(DeviceFilter(or)).totalItems)
        assertEquals(listOf(device), devices.search(DeviceFilter(!or)).items)
        assertEquals(0L, devices.search(DeviceFilter(!and)).totalItems)
    }

    @Test
    fun shouldSearchTemplatesByCreationAndUpdateDates() = runBlocking {
        val first = template("first", "first").copy(updatedAt = timestamp + 3.seconds)
        val second = template("second", "first").copy(
            createdAt = timestamp + 2.seconds,
            updatedAt = timestamp + 4.seconds,
        )
        templates.upsert(first)
        templates.upsert(second)

        val createdFrom = ExerciseTemplateFilter(ExerciseTemplateFilter.CreatedAt(from = second.createdAt))
        val createdBefore = ExerciseTemplateFilter(ExerciseTemplateFilter.CreatedAt(before = second.createdAt))
        val updatedFrom = ExerciseTemplateFilter(ExerciseTemplateFilter.UpdatedAt(from = second.updatedAt))
        val updatedBefore = ExerciseTemplateFilter(ExerciseTemplateFilter.UpdatedAt(before = second.updatedAt))
        assertEquals(listOf(second), templates.search(createdFrom).items)
        assertEquals(listOf(first), templates.search(createdBefore).items)
        assertEquals(listOf(second), templates.search(updatedFrom).items)
        assertEquals(listOf(first), templates.search(updatedBefore).items)
        assertTrue(templates.search(ExerciseTemplateFilter(ExerciseTemplateFilter.CreatedAt())).items.isEmpty())
        assertTrue(templates.search(ExerciseTemplateFilter(ExerciseTemplateFilter.UpdatedAt())).items.isEmpty())

        val updatedInRange = ExerciseTemplateFilter(
            ExerciseTemplateFilter.UpdatedAt(from = first.updatedAt, before = second.updatedAt),
        )
        val page = templates.observeSearch(updatedInRange).produceIn(observerScope)
        assertEquals(Page(listOf(first), 20, 0, 1), page.next())

        templates.upsert(first.copy(updatedAt = second.updatedAt))
        assertEquals(Page(emptyList<ExerciseTemplate>(), 20, 0, 0), page.next())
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
        assertEquals(listOf(noDevices, onlyA, bench), templates.search(ExerciseTemplateFilter(SupportsAppVersion(2))).items)
        assertEquals(
            listOf(noDevices, onlyA, both, tooNew, bench),
            templates.search(ExerciseTemplateFilter(RequiredDevicesAvailable(setOf(a.id, b.id)))).items,
        )
        assertEquals(
            listOf(noDevices, onlyA, tooNew),
            templates.search(ExerciseTemplateFilter(RequiredDevicesAvailable(setOf(a.id)))).items,
        )
        assertEquals(listOf(noDevices), templates.search(ExerciseTemplateFilter(RequiredDevicesAvailable(emptySet()))).items)
        assertEquals(listOf(noDevices), templates.search(ExerciseTemplateFilter(RequiredDevicesAvailable(setOf("unknown")))).items)

        val compatible = And(SupportsAppVersion(3), RequiredDevicesAvailable(setOf(a.id, b.id)))
        val combined = ExerciseTemplateFilter(
            where = And(ExerciseTemplateFilter.NameLike("%sQuAt%"), compatible),
        )
        val firstPage = templates.search(combined, PageRequest(limit = 2))
        assertEquals(Page(listOf(noDevices, onlyA), 2, 0, 3), firstPage)
        assertEquals(2L, firstPage.totalPages)
        assertEquals(1L, firstPage.remainingItems)
        assertEquals(1L, firstPage.remainingPages)
        assertEquals(Page(listOf(both), 2, 2, 3), templates.search(combined, PageRequest(limit = 2, offset = 2)))
        assertEquals(Page(emptyList<ExerciseTemplate>(), 2, 4, 3), templates.search(combined, PageRequest(limit = 2, offset = 4)))
        val missing = ExerciseTemplateFilter(And(ExerciseTemplateFilter.NameLike("%missing%"), compatible))
        assertEquals(0L, templates.search(missing).totalItems)
    }

    @Test
    fun shouldSearchTemplateNamePatternsAndBindParameters() = runBlocking {
        val device = Device("device", "Sensor", "1.0")
        insertDevice(device)
        val literal = template("literal", "first").copy(name = "100%_\\ Squat", requiredDevices = listOf(device))
        val other = template("other", "first").copy(name = "100AB\\ Squat")
        templates.upsert(literal)
        templates.upsert(other)

        val literalName = ExerciseTemplateFilter(ExerciseTemplateFilter.NameLike("%\\%\\_\\\\%"))
        val anyName = ExerciseTemplateFilter(ExerciseTemplateFilter.NameLike("%%"))
        assertEquals(Page(listOf(literal), 20, 0, 1), templates.search(literalName))
        assertEquals(templates.getAvailable(), templates.search(anyName).items)
        assertEquals(0L, templates.search(ExerciseTemplateFilter(ExerciseTemplateFilter.NameLike("%%' OR 1=1 --%"))).totalItems)
        val deviceFilter = ExerciseTemplateFilter(RequiredDevicesAvailable(setOf("device') OR 1=1 --")))
        assertEquals(Page(listOf(other), 20, 0, 1), templates.search(deviceFilter))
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
        val compatible = And(ExerciseTemplateFilter.NameLike("%squat%"), SupportsAppVersion(2))
        val filter = ExerciseTemplateFilter(And(compatible, RequiredDevicesAvailable(setOf(a.id))))
        val visible = templates.observeSearch(filter, PageRequest(limit = 1)).produceIn(observerScope)
        val beyondEnd = templates.observeSearch(filter, PageRequest(limit = 1, offset = 10)).produceIn(observerScope)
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
        val noDevicesFilter = ExerciseTemplateFilter(And(compatible, RequiredDevicesAvailable(emptySet())))
        val noDevices = templates.observeSearch(noDevicesFilter, PageRequest(limit = 1)).produceIn(observerScope)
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
        val filter = ExerciseTemplateFilter(And(SupportsAppVersion(2), RequiredDevicesAvailable(emptySet())))
        val visible = templates.observeSearch(filter, PageRequest(limit = 1)).produceIn(observerScope)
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
    fun shouldMatchExactPrefixSuffixAndWildcardNamePatterns() = runBlocking {
        val alphaDevice = Device("alpha", "Alpha sensor", "1")
        val betaDevice = Device("beta", "Sensor beta", "1")
        listOf(alphaDevice, betaDevice).forEach { insertDevice(it) }
        val alphaTemplate = template("alpha", "first").copy(name = "Alpha squat")
        val betaTemplate = template("beta", "first").copy(name = "Squat beta")
        listOf(alphaTemplate, betaTemplate).forEach { templates.upsert(it) }
        val alphaExercise = exercise("alpha", alphaTemplate).copy(name = "Alpha squat")
        val betaExercise = exercise("beta", betaTemplate).copy(name = "Squat beta")
        listOf(alphaExercise, betaExercise).forEach { exercises.upsert(it) }

        val cases = listOf(
            "" to emptyList<String>(),
            "alpha squat" to listOf("alpha"),
            "squat" to emptyList(),
            "alpha%" to listOf("alpha"),
            "%beta" to listOf("beta"),
            "%squat%" to listOf("alpha", "beta"),
            "Alpha squ_t" to listOf("alpha"),
            "%" to listOf("alpha", "beta"),
        )
        for ((pattern, ids) in cases) {
            assertEquals(pattern, ids, exercises.search(ExerciseFilter(ExerciseFilter.NameLike(pattern))).items.map { it.id })
            assertEquals(pattern, ids, templates.search(ExerciseTemplateFilter(ExerciseTemplateFilter.NameLike(pattern))).items.map { it.id })
            val devicePattern = pattern.replace("squat", "sensor").replace("squ_t", "sens_r")
            assertEquals(pattern, ids, devices.search(DeviceFilter(DeviceFilter.NameLike(devicePattern))).items.map { it.id })
        }
    }

    @Test
    fun shouldSortExercisePagesByEveryFieldInBothDirections() = runBlocking {
        val firstTemplate = template("template-a", "first")
        val lastTemplate = template("template-z", "first")
        listOf(firstTemplate, lastTemplate).forEach { templates.upsert(it) }
        val a = exercise("a", lastTemplate).copy(
            name = "Bravo", createdAt = timestamp + 1.seconds, updatedAt = timestamp + 5.seconds,
            startedAt = timestamp + 10.seconds, endedAt = timestamp + 60.seconds,
            result = result(lastTemplate, sets = 2), countedSets = 2,
        )
        val b = exercise("b", firstTemplate).copy(
            name = "Alpha", status = Exercise.Status.FINISHED,
            createdAt = timestamp + 2.seconds, updatedAt = timestamp + 3.seconds,
            startedAt = timestamp + 20.seconds,
        )
        val c = exercise("c", firstTemplate).copy(
            name = "Bravo", status = Exercise.Status.IN_PROGRESS,
            createdAt = timestamp + 1.seconds, updatedAt = timestamp + 4.seconds,
            startedAt = timestamp + 10.seconds, endedAt = timestamp + 40.seconds,
            result = result(firstTemplate, sets = 1), countedSets = 1,
        )
        listOf(c, a, b).forEach { exercises.upsert(it) }
        val orders = mapOf(
            ExerciseFilter.Column.NAME to (listOf(b, a, c) to listOf(a, c, b)),
            ExerciseFilter.Column.STATUS to (listOf(a, b, c) to listOf(c, b, a)),
            ExerciseFilter.Column.TEMPLATE_ID to (listOf(b, c, a) to listOf(a, b, c)),
            ExerciseFilter.Column.CREATED_AT to (listOf(a, c, b) to listOf(b, a, c)),
            ExerciseFilter.Column.UPDATED_AT to (listOf(b, c, a) to listOf(a, c, b)),
            ExerciseFilter.Column.STARTED_AT to (listOf(a, c, b) to listOf(b, a, c)),
            ExerciseFilter.Column.ENDED_AT to (listOf(b, c, a) to listOf(a, c, b)),
            ExerciseFilter.Column.COUNTED_SETS to (listOf(b, c, a) to listOf(a, c, b)),
        )
        for ((sortBy, directions) in orders) {
            for (ascending in listOf(true, false)) {
                val filter = ExerciseFilter(sort = Sortable(sortBy, ascending = ascending))
                val expected = if (ascending) directions.first else directions.second
                assertEquals("$sortBy ascending=$ascending", expected, exercises.search(filter).items)
                assertEquals(expected, exercises.observeSearch(filter).first().items)
                expected.forEachIndexed { offset, item ->
                    assertEquals(Page(listOf(item), 1, offset, 3), exercises.search(filter, PageRequest(1, offset)))
                }
                assertEquals(Page(emptyList<Exercise>(), 1, 5, 3), exercises.search(filter, PageRequest(1, 5)))
            }
        }
        val byName = ExerciseFilter(sort = Sortable(ExerciseFilter.Column.NAME, ascending = false))
        val sorted = exercises.observeSearch(byName, PageRequest(limit = 1)).produceIn(observerScope)
        assertEquals(listOf(a), sorted.next().items)
        exercises.upsert(b.copy(name = "Zulu"))
        assertEquals(listOf(b.copy(name = "Zulu")), sorted.next().items)
    }

    @Test
    fun shouldSortDevicePagesByEveryFieldInBothDirections() = runBlocking {
        val a = Device("a", "Bravo", "2.0")
        val b = Device("b", "Alpha", "1.0")
        val c = Device("c", "Bravo", "1.0")
        listOf(c, a, b).forEach { insertDevice(it) }
        val orders = mapOf(
            DeviceFilter.Column.NAME to (listOf(b, a, c) to listOf(a, c, b)),
            DeviceFilter.Column.FIRMWARE_VERSION to (listOf(b, c, a) to listOf(a, b, c)),
        )
        for ((sortBy, directions) in orders) {
            for (ascending in listOf(true, false)) {
                val filter = DeviceFilter(sort = Sortable(sortBy, ascending = ascending))
                val expected = if (ascending) directions.first else directions.second
                assertEquals(expected, devices.search(filter).items)
                assertEquals(expected, devices.observeSearch(filter).first().items)
                expected.forEachIndexed { offset, item ->
                    assertEquals(Page(listOf(item), 1, offset, 3), devices.search(filter, PageRequest(1, offset)))
                }
            }
        }
        val byFirmwareVersion = DeviceFilter(sort = Sortable(DeviceFilter.Column.FIRMWARE_VERSION, ascending = true))
        val sorted = devices.observeSearch(byFirmwareVersion, PageRequest(limit = 1)).produceIn(observerScope)
        assertEquals(listOf(b), sorted.next().items)
        database.execute("UPDATE DEVICE SET firmware_version = ? WHERE id = ?", listOf("3.0", b.id))
        assertEquals(listOf(c), sorted.next().items)
    }

    @Test
    fun shouldSortTemplatePagesWithoutSplittingTheirDeviceRows() = runBlocking {
        val requiredDevices = listOf(Device("left", "Left", "1"), Device("right", "Right", "1"))
        requiredDevices.forEach { insertDevice(it) }
        val a = template("a", "first").copy(
            name = "Bravo", requiredDevices = requiredDevices,
            createdAt = timestamp + 1.seconds, updatedAt = timestamp + 5.seconds,
        )
        val b = template("b", "first").copy(
            name = "Alpha", requiredDevices = requiredDevices,
            createdAt = timestamp + 2.seconds, updatedAt = timestamp + 3.seconds,
        )
        val c = template("c", "first").copy(
            name = "Bravo", requiredDevices = requiredDevices,
            createdAt = timestamp + 1.seconds, updatedAt = timestamp + 4.seconds,
        )
        listOf(c, a, b).forEach { templates.upsert(it) }
        assertEquals(listOf(b, c, a), templates.search().items)
        val orders = mapOf(
            ExerciseTemplateFilter.Column.NAME to (listOf(b, a, c) to listOf(a, c, b)),
            ExerciseTemplateFilter.Column.CREATED_AT to (listOf(a, c, b) to listOf(b, a, c)),
            ExerciseTemplateFilter.Column.UPDATED_AT to (listOf(b, c, a) to listOf(a, c, b)),
        )
        for ((sortBy, directions) in orders) {
            for (ascending in listOf(true, false)) {
                val filter = ExerciseTemplateFilter(sort = Sortable(sortBy, ascending = ascending))
                val expected = if (ascending) directions.first else directions.second
                assertEquals(expected, templates.search(filter).items)
                assertEquals(expected, templates.observeSearch(filter).first().items)
                expected.forEachIndexed { offset, item ->
                    assertEquals(Page(listOf(item), 1, offset, 3), templates.search(filter, PageRequest(1, offset)))
                }
                assertEquals(Page(emptyList<ExerciseTemplate>(), 1, 5, 3), templates.search(filter, PageRequest(1, 5)))
            }
        }
        val byName = ExerciseTemplateFilter(sort = Sortable(ExerciseTemplateFilter.Column.NAME, ascending = true))
        val sorted = templates.observeSearch(byName, PageRequest(limit = 1)).produceIn(observerScope)
        assertEquals(listOf(b), sorted.next().items)
        templates.upsert(b.copy(name = "Zulu"))
        assertEquals(listOf(a), sorted.next().items)
    }

    @Test
    fun shouldRejectDeletedOrMissingDeviceAndTemplateTakeoverWithoutChangingTemplate() = runBlocking {
        val device = Device("device", "Sensor", "1")
        insertDevice(device)
        val deleted = device.copy(id = "deleted")
        insertDevice(deleted)
        database.execute("UPDATE DEVICE SET deleted_at = ? WHERE id = ?", listOf(1L, deleted.id))
        val owned = template("owned", "first").copy(requiredDevices = listOf(device))
        templates.upsert(owned)
        assertEquals(listOf(device.id), database.getAll(
            "SELECT id_device FROM EXERCISE_TEMPLATE_DEVICE WHERE id_exercise_template = ?", listOf(owned.id),
        ) { it.getString("id_device") })
        for (invalidDevice in listOf(deleted, device.copy(id = "missing"))) {
            val invalid = owned.copy(name = "Changed", requiredDevices = listOf(device, invalidDevice))
            assertTrue(runCatching { templates.upsert(invalid) }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(owned, templates.getById(owned.id))
            assertEquals(listOf(device.id), database.getAll(
                "SELECT id_device FROM EXERCISE_TEMPLATE_DEVICE WHERE id_exercise_template = ?", listOf(owned.id),
            ) { it.getString("id_device") })
        }
        val shared = template("shared", null)
        insertSharedTemplate(shared)
        assertTrue(runCatching { templates.upsert(shared.copy(userId = "first")) }.exceptionOrNull() is IllegalArgumentException)
        auth.setUser("second")
        assertTrue(runCatching { templates.upsert(owned.copy(userId = "second")) }.exceptionOrNull() is IllegalArgumentException)
        auth.setUser("first")
        assertEquals(owned.name, templates.getById(owned.id)?.name)
    }

    @Test
    fun shouldRejectDataIdentityConflictsWithoutChangingEitherExercise() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val first = exercise("first", template)
        val second = exercise("second", template)
        listOf(first, second).forEach { exercises.upsert(it) }
        val data = ExerciseData(id = "data", exerciseId = "first", createdAt = timestamp)
        exerciseData.upsert(data)
        assertTrue(runCatching { exerciseData.upsert(data.copy(exerciseId = "second")) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { exerciseData.upsert(data.copy(id = "other-data")) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(data, exerciseData.getById(data.id))
        assertEquals(data, exerciseData.getByExerciseId("first"))
        assertNull(exerciseData.getByExerciseId("second"))
        assertNull(exerciseData.getById("missing"))
        assertEquals(first, exercises.getById("first"))
        assertEquals(second, exercises.getById("second"))
        auth.setUser("second")
        assertNull(exerciseData.getById(data.id))
        auth.setUser(null)
        assertNull(exerciseData.getById(data.id))
    }

    @Test
    fun shouldSynchronizeCountedSetsOnUpsertAndResultUpdate() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val original = exercise("exercise", template)
        val observed = exercises.observeById("exercise").produceIn(observerScope)
        assertNull(observed.next())
        exercises.upsert(original)
        assertEquals(original, observed.next())

        val withSets = original.copy(result = result(template, sets = 3), countedSets = 3)
        exercises.upsert(withSets.copy(countedSets = 0))
        assertEquals(withSets, observed.next())
        assertEquals(withSets, exercises.getById("exercise"))
        assertEquals(listOf(withSets), exercises.getAll())
        assertEquals(listOf(withSets), exercises.get(listOf("exercise")))
        assertEquals(listOf(withSets), exercises.search(ExerciseFilter(CountedSets(min = 3, max = 3))).items)
        assertEquals(3L, database.getOptional("SELECT counted_sets FROM EXERCISE WHERE id = ?", listOf("exercise")) {
            it.getLong("counted_sets")
        })

        val changedResult = result(template, sets = 1)
        exercises.updateResult("exercise", changedResult)
        val changed = requireNotNull(observed.next())
        assertEquals(withSets.copy(result = changedResult, countedSets = 1, updatedAt = changed.updatedAt), changed)
        exercises.updateResult("exercise", null)
        val cleared = requireNotNull(observed.next())
        assertNull(cleared.result)
        assertEquals(0, cleared.countedSets)

        exercises.upsert(withSets)
        assertEquals(withSets, observed.next())
        exercises.upsert(withSets.copy(result = null))
        assertEquals(original, observed.next())
        assertTrue(runCatching { exercises.upsert(original.copy(countedSets = -1)) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(original, exercises.getById("exercise"))
    }

    @Test
    fun shouldFilterCountedSetBoundsInclusivelyBeforePagination() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        val counts = listOf(0, 0, 1, 2, 2, 3)
        val saved = counts.mapIndexed { index, count ->
            exercise("exercise-$index", template).copy(
                name = if (index == 4) "Other" else "Alpha exercise",
                status = Exercise.Status.FINISHED,
                result = if (index == 0) null else result(template, sets = count),
                countedSets = count,
            ).also { exercises.upsert(it) }
        }
        val cases = listOf(
            ExerciseFilter() to saved,
            ExerciseFilter(CountedSets(min = 0)) to saved,
            ExerciseFilter(CountedSets(max = Int.MAX_VALUE)) to saved,
            ExerciseFilter(CountedSets(min = 0, max = 0)) to saved.take(2),
            ExerciseFilter(CountedSets(min = 2)) to saved.drop(3),
            ExerciseFilter(CountedSets(max = 1)) to saved.take(3),
            ExerciseFilter(CountedSets(min = 1, max = 2)) to saved.subList(2, 5),
            ExerciseFilter(CountedSets(min = 2, max = 2)) to saved.subList(3, 5),
            ExerciseFilter(CountedSets(min = 4)) to emptyList(),
        )
        for ((range, expected) in cases) {
            for (ascending in listOf(true, false)) {
                val filter = range.copy(sort = Sortable(ExerciseFilter.Column.COUNTED_SETS, ascending))
                val ordered = if (ascending) expected else expected.sortedByDescending { it.countedSets }
                assertEquals(ordered, exercises.search(filter).items)
                assertEquals(ordered, exercises.observeSearch(filter).first().items)
                for (offset in listOf(0, 2, 4, 8)) {
                    val page = Page(ordered.drop(offset).take(2), 2, offset, ordered.size.toLong())
                    assertEquals(page, exercises.search(filter, PageRequest(limit = 2, offset = offset)))
                }
            }
        }
        fun matching(status: Exercise.Status) = ExerciseFilter(
            where = And(
                ExerciseFilter.NameLike("%Alpha%"),
                Status(status),
                TemplateIs(template.id),
                StartedAt(from = timestamp, before = timestamp + 1.seconds),
                CountedSets(min = 1, max = 2),
            ),
        )
        assertEquals(listOf(saved[2], saved[3]), exercises.search(matching(Exercise.Status.FINISHED)).items)
        assertEquals(0L, exercises.search(matching(Exercise.Status.CREATED)).totalItems)
    }

    @Test
    fun shouldObserveCountedSetMembershipOrderingAndTotalsAfterResultChanges() = runBlocking {
        val template = template("template", "first")
        templates.upsert(template)
        for ((id, count) in listOf("a" to 2, "b" to 1, "c" to 0)) {
            exercises.upsert(exercise(id, template).copy(result = result(template, sets = count), countedSets = count))
        }
        val filter = ExerciseFilter(
            where = CountedSets(min = 1, max = 3),
            sort = Sortable(ExerciseFilter.Column.COUNTED_SETS, ascending = false),
        )
        val visible = exercises.observeSearch(filter, PageRequest(limit = 1, offset = 1)).produceIn(observerScope)
        val beyondEnd = exercises.observeSearch(filter, PageRequest(limit = 1, offset = 10)).produceIn(observerScope)
        suspend fun expect(id: String?, count: Int, total: Long) {
            val page = visible.next()
            assertEquals(listOfNotNull(id), page.items.map { it.id })
            assertEquals(total, page.totalItems)
            page.items.forEach {
                assertEquals(count, it.countedSets)
                assertEquals(count, it.result?.sets?.size)
            }
        }
        expect("b", 1, 2)
        assertEquals(Page(emptyList<Exercise>(), 1, 10, 2), beyondEnd.next())
        exercises.updateResult("c", result(template, sets = 3))
        expect("a", 2, 3)
        assertEquals(Page(emptyList<Exercise>(), 1, 10, 3), beyondEnd.next())
        exercises.updateResult("a", result(template, sets = 3))
        expect("c", 3, 3)
        exercises.updateResult("b", result(template, sets = 4))
        expect("c", 3, 2)
        assertEquals(Page(emptyList<Exercise>(), 1, 10, 2), beyondEnd.next())
        exercises.updateResult("a", null)
        expect(null, 0, 1)
        assertEquals(Page(emptyList<Exercise>(), 1, 10, 1), beyondEnd.next())
        exercises.updateResult("c", result(template, sets = 0))
        expect(null, 0, 0)
        assertEquals(Page(emptyList<Exercise>(), 1, 10, 0), beyondEnd.next())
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

    private suspend fun assertDataWritesRejected(exerciseId: String, data: ExerciseData) {
        val operations = listOf<suspend () -> Unit>(
            { exerciseData.upsert(data.copy(exerciseId = exerciseId)) },
            { exerciseData.delete(exerciseId) },
        )
        operations.forEach { operation ->
            val failure = runCatching { operation() }.exceptionOrNull()
            assertTrue("Expected a rejected DATA write, got $failure", failure is IllegalArgumentException)
        }
    }

    private fun exercise(id: String?, template: ExerciseTemplate) = Exercise(
        id = id,
        name = "Exercise",
        templateId = template.id,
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
