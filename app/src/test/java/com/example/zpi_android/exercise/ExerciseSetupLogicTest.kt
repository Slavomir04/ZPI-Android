package com.example.zpi_android.exercise

import com.example.zpi_android.data.ble.BluetoothAvailability
import com.example.zpi_android.data.ble.CompositeSensorManager
import com.example.zpi_android.data.ble.DeviceButtonPress
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.IBluetoothStateMonitor
import com.example.zpi_android.data.simulation.SimulatedGimuHub
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.MotionAnalysis
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.domain.pagination.Page
import com.example.zpi_android.ui.common.AppRoutes
import com.example.zpi_android.ui.exercise.TemplateListItem
import com.example.zpi_android.ui.exercise.TemplateUsage
import com.example.zpi_android.ui.exercise.formatLastRun
import com.example.zpi_android.ui.exercise.orderTemplates
import com.example.zpi_android.ui.exercise.templateUsage
import java.time.ZoneId
import java.util.Collections
import kotlin.time.Duration.Companion.days
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Logika szablonów z symetrią, listy szablonów i przygotowania ćwiczenia (czysty JVM).
 */
@OptIn(ExperimentalTime::class)
class ExerciseSetupLogicTest {

    private val epoch = Instant.fromEpochMilliseconds(1_790_000_000_000)

    private fun template(id: String, name: String, created: Instant, settings: TrackingSettingsStep = TrackingSettingsStep()) =
        ExerciseTemplate(id = id, userId = "me", name = name, sequenceJson = TrainingPlan(listOf(SetStep(8, 50.0)), settings).toSequence(), createdAt = created)

    private fun item(t: ExerciseTemplate, lastRun: Instant? = null) =
        TemplateListItem(t, t.trainingPlan(), isOwned = true, usage = lastRun?.let { TemplateUsage(it, 1) })

    /** Atrapa repozytorium ćwiczeń – logika domeny sprawdzana bez bazy. */
    private class FakeExerciseRepository(initial: List<Exercise>) : IExerciseRepository {
        val store = MutableStateFlow(initial)
        override suspend fun upsert(exercise: Exercise): String = error("nieużywane")
        override suspend fun getById(id: String) = store.value.firstOrNull { it.id == id }
        override suspend fun getAll() = store.value
        override suspend fun search(filter: ExerciseFilter, limit: Int, offset: Int) =
            store.value.let { Page(it.drop(offset).take(limit), limit, offset, it.size.toLong()) }
        override fun observeById(id: String): Flow<Exercise?> = store.map { list -> list.firstOrNull { it.id == id } }
        override fun observeAll(): Flow<List<Exercise>> = store
        override fun observeSearch(filter: ExerciseFilter, limit: Int, offset: Int) = store.map { exercises ->
            Page(exercises.drop(offset).take(limit), limit, offset, exercises.size.toLong())
        }
        override suspend fun deleteById(id: String) = Unit
    }

    @Test
    fun `symetria wymusza wykrywanie powtorzen i dynamike, ale nie ich widocznosc`() {
        val settings = TrackingSettingsStep(movementDynamics = false, repCounting = false, symmetryTracking = true)
        assertEquals(setOf(MotionAnalysis.SYMMETRY), settings.visibleStatistics)
        assertEquals(setOf(MotionAnalysis.SYMMETRY, MotionAnalysis.REPS, MotionAnalysis.DYNAMICS), settings.requiredAnalyses)
        assertEquals(2, settings.requiredActiveDevices)
        assertEquals(1, TrackingSettingsStep().requiredActiveDevices)
    }

    @Test
    fun `lista sortuje po ostatnim uruchomieniu, potem po dacie utworzenia`() {
        val items = listOf(
            item(template("A", "Wiosłowanie hantlą", epoch)),
            item(template("B", "Przysiąd ze sztangą", epoch + 2.days)),
            item(template("C", "Martwy ciąg", epoch - 10.days), lastRun = epoch + 5.days),
            item(template("D", "Wyciskanie leżąc", epoch - 5.days), lastRun = epoch + 3.days),
        )
        assertEquals(listOf("C", "D", "B", "A"), orderTemplates(items, "").map { it.template.id })
        assertEquals(listOf("B"), orderTemplates(items, "przysiad").map { it.template.id })
        assertEquals(listOf("A"), orderTemplates(items, " WIOSLO ").map { it.template.id })
        assertTrue(orderTemplates(items, "bieg").isEmpty())
    }

    @Test
    fun `historia daje ostatnie uruchomienie i liczbe, a lekki model nie zawiera surowych probek`() = runBlocking {
        val t = template("C", "Martwy ciąg", epoch)
        val runs = listOf(epoch, epoch + 5.days).mapIndexed { index, at ->
            Exercise(id = "run-$index", name = t.name, exerciseTemplate = t, status = Exercise.Status.FINISHED, createdAt = at, data = ExerciseData())
        }
        assertEquals(TemplateUsage(epoch + 5.days, 2), templateUsage(runs)["C"])
        val repository = FakeExerciseRepository(runs)
        assertEquals(2, repository.observeHistoryItems().first().size)
    }

    @Test
    fun `data ostatniego uruchomienia liczona w dniach kalendarzowych`() {
        val zone = ZoneId.of("Europe/Warsaw")
        val now = Instant.parse("2026-10-27T05:00:00Z")
        assertEquals("dziś", formatLastRun(Instant.parse("2026-10-27T04:00:00Z"), now, zone))
        assertEquals("wczoraj", formatLastRun(Instant.parse("2026-10-26T22:30:00Z"), now, zone))
        assertEquals("3 dni temu", formatLastRun(now - 3.days, now, zone))
        assertEquals("27.09.2026", formatLastRun(now - 30.days, now, zone))
    }

    @Test
    fun `przypisanie stron i trasa treningu`() {
        val assignment = SideAssignment("D4:8A:FC:12:3F:A1", "D4:8A:FC:12:77:0B", SideAssignment.Method.MANUAL)
        assertEquals(BodySide.LEFT, assignment.sideOf("D4:8A:FC:12:3F:A1"))
        assertEquals("D4:8A:FC:12:77:0B", assignment.swapped().leftDeviceId)
        assertEquals(
            "exercise_session/S?left=D4%3A8A%3AFC%3A12%3A3F%3AA1&right=D4%3A8A%3AFC%3A12%3A77%3A0B&sideMethod=MANUAL",
            AppRoutes.exerciseSession("S", assignment),
        )
        assertEquals("exercise_session/P", AppRoutes.exerciseSession("P"))
    }

    @Test
    fun `symulowany przycisk dociera przez CompositeSensorManager tylko z polaczonego modulu`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val hub = SimulatedGimuHub(scope, isEnabled = true, nowMicros = { System.nanoTime() / 1_000 }, connectDelayMs = 50, serviceDiscoveryDelayMs = 10)
        val bluetooth = object : IBluetoothStateMonitor {
            override val availability = MutableStateFlow(BluetoothAvailability.OFF)
            override fun hasPermissions() = false
            override fun refresh() = Unit
        }
        val composite = CompositeSensorManager({ error("BLE nie powinno powstać") }, bluetooth, hub, scope, warn = { _, _ -> })
        val presses = Collections.synchronizedList(ArrayList<DeviceButtonPress>())
        val job = scope.launch { composite.buttonPresses.collect { presses += it } }
        val id = hub.addDevice()!!
        delay(100)
        assertFalse("niepołączony moduł nie wysyła zdarzeń", hub.simulateButtonPress(id))
        composite.connect(id)
        delay(300)
        assertEquals(DeviceConnectionState.DEVICE_STATE_CONNECTED, composite.connectionStatesFlow.replayCache.last()[id])
        assertTrue(hub.simulateButtonPress(id))
        delay(100)
        assertEquals(listOf(id), presses.map { it.deviceId })
        assertTrue(composite.supportsButton(id))
        assertFalse("prawdziwy moduł bez obsługi przycisku", composite.supportsButton("D4:8A:FC:12:3F:A1"))
        assertNull(SimulatedGimuHub(scope, isEnabled = false, nowMicros = { 0L }).addDevice())
        job.cancel()
        scope.cancel()
    }
}
