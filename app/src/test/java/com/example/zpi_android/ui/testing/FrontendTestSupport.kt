package com.example.zpi_android.ui.testing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.ble.BleScanState
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.DeviceInfo
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.domain.auth.AuthState
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.auth.SignUpOutcome
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseDataRepository
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelTestRule : TestWatcher() {
    val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private var nextKey = 0

    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    fun <T : ViewModel> keep(model: T): T = model.also { store.put("model-${nextKey++}", it) }

    fun clear() {
        store.clear()
        dispatcher.scheduler.runCurrent()
    }

    override fun finished(description: Description) {
        try {
            clear()
        } finally {
            Dispatchers.resetMain()
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
fun <T> TestScope.observe(flow: Flow<T>) = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
    flow.collect {}
}

class FrontendFixtures {
    val user = MutableStateFlow<AuthUser?>(AuthUser("user", "user@example.com"))
    val authState = MutableStateFlow<AuthState>(AuthState.NotAuthenticated())
    val templates = MutableStateFlow<List<ExerciseTemplate>>(emptyList())
    val exercises = MutableStateFlow<List<Exercise>>(emptyList())
    val entry = MutableStateFlow<Exercise?>(null)
    val availableDevices = MutableStateFlow(hashMapOf<String, DeviceInfo>())
    val connections = MutableStateFlow(hashMapOf<String, DeviceConnectionState>())
    val scanState = MutableStateFlow(BleScanState())
    val imu = MutableSharedFlow<ImuData>(extraBufferCapacity = 32)

    val auth = mockk<IAuthRepository> {
        every { user } returns this@FrontendFixtures.user
        every { state } returns authState
        coEvery { signIn(any(), any()) } just Runs
        coEvery { signUp(any(), any()) } returns SignUpOutcome.SignedIn
        coEvery { sendPasswordReset(any()) } just Runs
        coEvery { signOut() } coAnswers {
            this@FrontendFixtures.user.value = null
            authState.value = AuthState.NotAuthenticated(isSignOut = true)
        }
    }
    val templateRepository = mockk<IExerciseTemplateRepository> {
        every { observeAvailable() } returns templates
        coEvery { getById(any()) } answers { templates.value.find { it.id == firstArg<String>() } }
        coEvery { get(any<List<String>>()) } answers { templates.value.filter { it.id in firstArg<List<String>>() } }
        coEvery { upsert(any()) } just Runs
        coEvery { deleteById(any()) } just Runs
    }
    val exerciseRepository = mockk<IExerciseRepository> {
        every { observeAll() } returns exercises
        every { observeById(any()) } returns entry
        coEvery { upsert(any()) } answers { firstArg<Exercise>().id ?: "saved-exercise" }
        coEvery { updateResult(any(), any()) } just Runs
    }
    val exerciseData = mockk<IExerciseDataRepository> {
        coEvery { getByExerciseId(any()) } returns null
        coEvery { upsert(any()) } just Runs
    }
    val sensors = mockk<IBleSensorManager> {
        every { availableDevicesFlow } returns availableDevices
        every { connectionStatesFlow } returns connections
        every { scanStateFlow } returns scanState
        every { imuDataFlow } returns imu
        every { receivedReadsPerFrameFlow } returns MutableStateFlow(hashMapOf())
        every { startScanning() } just Runs
        every { stopScanning() } just Runs
        every { connect(any()) } just Runs
        every { disconnect(any()) } just Runs
    }
}

fun testTemplate(id: String = "template", userId: String? = "user", name: String = "Martwy ciąg") = ExerciseTemplate(
    id = id,
    userId = userId,
    name = name,
    sequenceJson = listOf(TrackingSettingsStep(), SetStep(reps = 5, weightKg = 80.0)),
    createdAt = Instant.fromEpochMilliseconds(0),
)

fun testExercise(
    id: String = "exercise",
    templateId: String = "template",
    startedAtMs: Long = System.currentTimeMillis(),
): Exercise = Exercise(
    id = id,
    name = "Trening $id",
    templateId = templateId,
    status = Exercise.Status.FINISHED,
    createdAt = Instant.fromEpochMilliseconds(startedAtMs),
    result = ExerciseResult(
        template = TemplateSnapshot(templateId, "Martwy ciąg", TrackingSettingsStep(), listOf(SetStep(5, 80.0))),
        startedAtEpochMs = startedAtMs,
        finishedAtEpochMs = startedAtMs + 30_000,
        sets = listOf(SetRecord(1, plannedReps = 5, plannedWeightKg = 80.0, detectedReps = 5,
            startedAtEpochMs = startedAtMs, durationMs = 20_000)),
    ),
)
