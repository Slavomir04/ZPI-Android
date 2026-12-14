package com.example.zpi_android.ui.exercise.training

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import com.example.zpi_android.data.ble.DeviceConnectionState.DEVICE_STATE_CONNECTED
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.session.*
import com.example.zpi_android.ui.common.NavArgs
import com.example.zpi_android.ui.testing.*
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class TrainingViewModelTest {
    @get:Rule val main = ViewModelTestRule()
    private val fixtures = FrontendFixtures()
    private val live = MutableStateFlow(DeadLiftSessionState())
    private val result = DeadLiftSetResult(1_000, 10_000,
        listOf(Repetition(1, 0, 1000, 0.5, 0.8, 2.0)), emptyList(), false, null, null)

    @Before fun session() {
        fixtures.templates.value = listOf(testTemplate())
        fixtures.connections.value = hashMapOf("a" to DEVICE_STATE_CONNECTED)
        mockkConstructor(DeadLiftSession::class)
        every { anyConstructed<DeadLiftSession>().state } returns live
        coEvery { anyConstructed<DeadLiftSession>().open(any<List<String>>(), any()) } just Runs
        coEvery { anyConstructed<DeadLiftSession>().startSet(any()) } returns true
        coEvery { anyConstructed<DeadLiftSession>().finishSet() } returns result
        coEvery { anyConstructed<DeadLiftSession>().close() } just Runs
    }
    @After fun resetSession() = unmockkConstructor(DeadLiftSession::class)

    private fun TestScope.model() = main.keep(TrainingViewModel(
        SavedStateHandle(mapOf(NavArgs.TEMPLATE_ID to "template")), fixtures.templateRepository,
        fixtures.exerciseRepository, fixtures.exerciseData, fixtures.sensors, mockk(),
        mockk<Context> { every { assets } returns mockk() }, backgroundScope))

    private suspend fun TestScope.start(vm: TrainingViewModel) {
        runCurrent()
        vm.startSet()
        vm.uiState.first { it.stage == TrainingStage.IN_SET }
    }

    @Test fun missingSharedOrFailedTemplateCannotStartTraining() = runTest {
        fixtures.templates.value = emptyList()
        val missing = model()
        runCurrent()
        assertEquals(TrainingStage.UNAVAILABLE, missing.uiState.value.stage)
        fixtures.templates.value = listOf(testTemplate(userId = null))
        val shared = model()
        runCurrent()
        assertTrue(shared.uiState.value.unavailableReason!!.contains("Skopiuj"))
        coEvery { fixtures.templateRepository.getById(any()) } throws IllegalStateException("offline")
        val failed = model()
        runCurrent()
        assertEquals(TrainingStage.UNAVAILABLE, failed.uiState.value.stage)
        failed.startSet()
        coVerify(exactly = 0) { anyConstructed<DeadLiftSession>().open(any<List<String>>(), any()) }
    }

    @Test fun requiresConnectedModuleAndFinishesEmptyTrainingWithoutSave() = runTest {
        fixtures.connections.value = hashMapOf()
        val vm = model()
        runCurrent()
        assertFalse(vm.uiState.value.canStartSet)
        vm.startSet()
        vm.finishSet()
        vm.discardSet()
        vm.correctLastSet(4, 80.0)
        vm.finishTraining()
        assertEquals(TrainingStage.FINISHED, vm.uiState.value.stage)
        coVerify(exactly = 0) { fixtures.exerciseRepository.upsert(any()) }
    }

    @Test fun savesSetCorrectionsAndFinishedTraining() = runTest {
        val vm = model()
        start(vm)
        live.value = DeadLiftSessionState(setStartedAtMs = 1000, repetitions = result.repetitions)
        runCurrent()
        assertEquals(1, vm.uiState.value.live.repetitionCount)
        vm.finishSet()
        vm.finishSet()
        runCurrent()
        assertEquals(TrainingStage.SET_SUMMARY, vm.uiState.value.stage)
        assertEquals(2, vm.uiState.value.nextSetNumber)
        assertEquals(1, vm.uiState.value.lastRecord!!.detectedReps)
        coVerify(exactly = 1) { anyConstructed<DeadLiftSession>().finishSet() }
        coVerify(exactly = 1) { fixtures.exerciseData.upsert(any()) }
        vm.correctLastSet(3, 70.0)
        runCurrent()
        assertEquals(3, vm.uiState.value.lastRecord!!.effectiveReps)
        assertEquals(70.0, vm.uiState.value.lastRecord!!.effectiveWeightKg!!, 0.0)
        vm.continueTraining()
        assertEquals(TrainingStage.READY, vm.uiState.value.stage)
        vm.finishTraining()
        runCurrent()
        assertEquals(TrainingStage.FINISHED, vm.uiState.value.stage)
        assertNotNull(vm.uiState.value.finishedExerciseId)
        coVerify { fixtures.exerciseRepository.upsert(match { it.status == Exercise.Status.FINISHED && it.result!!.sets.single().effectiveReps == 3 }) }
    }

    @Test fun cancelsCountdownBeforeCalibrationAndSetStart() = runTest {
        fixtures.templates.value = listOf(testTemplate().copy(sequenceJson = listOf(TrackingSettingsStep(prepCountdownSeconds = 5), SetStep(5, 80.0))))
        val vm = model()
        runCurrent()
        vm.startSet()
        val countdown = vm.uiState.first { it.stage == TrainingStage.COUNTDOWN }
        assertEquals(5, countdown.countdownSeconds)
        vm.cancelPreparation()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(TrainingStage.READY, vm.uiState.value.stage)
        assertNull(vm.uiState.value.countdownSeconds)
        coVerify(exactly = 0) { anyConstructed<DeadLiftSession>().startSet(any()) }
    }

    @Test fun missingSensorDataAndSessionErrorAllowRetry() = runTest {
        coEvery { anyConstructed<DeadLiftSession>().startSet(any()) } returns false
        val vm = model()
        runCurrent()
        vm.startSet()
        vm.uiState.first { it.message != null }
        assertEquals(TrainingStage.READY, vm.uiState.value.stage)
        assertTrue(vm.uiState.value.message!!.contains("Brak danych"))
        vm.dismissMessage()
        coEvery { anyConstructed<DeadLiftSession>().startSet(any()) } throws IllegalStateException("session")
        vm.startSet()
        vm.uiState.first { it.message != null }
        assertEquals(TrainingStage.READY, vm.uiState.value.stage)
        vm.dismissMessage()
        assertNull(vm.uiState.value.message)
    }

    @Test fun discardedAndEmptySetsAreNotPersisted() = runTest {
        val vm = model()
        start(vm)
        vm.discardSet()
        runCurrent()
        assertEquals(TrainingStage.READY, vm.uiState.value.stage)
        coEvery { anyConstructed<DeadLiftSession>().finishSet() } returns null
        start(vm)
        vm.finishSet()
        runCurrent()
        assertEquals(TrainingStage.READY, vm.uiState.value.stage)
        coVerify(exactly = 0) { fixtures.exerciseRepository.upsert(any()); fixtures.exerciseData.upsert(any()) }
    }

    @Test fun failedSetSaveDoesNotAdvanceSetNumber() = runTest {
        coEvery { fixtures.exerciseRepository.upsert(any()) } throws IllegalStateException("offline")
        val vm = model()
        start(vm)
        vm.finishSet()
        runCurrent()
        assertEquals(TrainingStage.READY, vm.uiState.value.stage)
        assertEquals(1, vm.uiState.value.nextSetNumber)
        assertTrue(vm.uiState.value.recordedSets.isEmpty())
        assertNotNull(vm.uiState.value.message)
        coVerify(exactly = 0) { fixtures.exerciseData.upsert(any()) }
    }

    @Test fun chartFailurePreservesSavedSetAndCorrectionFailurePreservesOriginal() = runTest {
        coEvery { fixtures.exerciseData.upsert(any()) } throws IllegalStateException("charts")
        val vm = model()
        start(vm)
        vm.finishSet()
        runCurrent()
        assertEquals(TrainingStage.SET_SUMMARY, vm.uiState.value.stage)
        assertTrue(vm.uiState.value.message!!.contains("bez wykresów"))
        coEvery { fixtures.exerciseRepository.updateResult(any(), any()) } throws IllegalStateException("offline")
        vm.correctLastSet(9, 90.0)
        runCurrent()
        assertEquals(1, vm.uiState.value.lastRecord!!.effectiveReps)
        assertTrue(vm.uiState.value.message!!.contains("korekty"))
        coEvery { fixtures.exerciseRepository.upsert(any()) } throws IllegalStateException("offline")
        vm.finishTraining()
        runCurrent()
        assertEquals(TrainingStage.READY, vm.uiState.value.stage)
        assertTrue(vm.uiState.value.message!!.contains("zakończyć"))
    }

    @Test fun lostModuleCanBeReconnectedAndErrorsAreShown() = runTest {
        val vm = model()
        start(vm)
        fixtures.connections.value = hashMapOf()
        runCurrent()
        assertTrue(vm.uiState.value.isModuleDisconnected)
        vm.reconnect()
        verify(exactly = 1) { fixtures.sensors.connect("a") }
        every { fixtures.sensors.connect("a") } throws SecurityException("permission")
        vm.reconnect()
        assertNotNull(vm.uiState.value.message)
        fixtures.connections.value = hashMapOf("a" to DEVICE_STATE_CONNECTED)
        runCurrent()
        assertFalse(vm.uiState.value.isModuleDisconnected)
    }

    @Test fun repeatedStartDuringOpeningCreatesOnlyOneSession() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        coEvery { anyConstructed<DeadLiftSession>().open(any<List<String>>(), any()) } coAnswers {
            entered.complete(Unit)
            release.await()
        }
        val vm = model()
        runCurrent()
        vm.startSet()
        entered.await()
        vm.startSet()
        release.complete(Unit)
        vm.uiState.first { it.stage == TrainingStage.IN_SET }
        coVerify(exactly = 1) { anyConstructed<DeadLiftSession>().open(any<List<String>>(), any()) }
    }

    @Test fun repeatedFinishTrainingWritesOnlyOnce() = runTest {
        val vm = model()
        start(vm)
        vm.finishSet()
        runCurrent()
        val release = CompletableDeferred<Unit>()
        coEvery { fixtures.exerciseRepository.upsert(match { it.status == Exercise.Status.FINISHED }) } coAnswers {
            release.await()
            firstArg<Exercise>().id!!
        }
        vm.finishTraining()
        vm.finishTraining()
        runCurrent()
        release.complete(Unit)
        runCurrent()
        vm.finishTraining()
        runCurrent()
        assertEquals(TrainingStage.FINISHED, vm.uiState.value.stage)
        coVerify(exactly = 1) { fixtures.exerciseRepository.upsert(match { it.status == Exercise.Status.FINISHED }) }
    }
}
