package com.example.zpi_android.ui.mainscreen

import com.example.zpi_android.data.ble.DeviceConnectionState.*
import com.example.zpi_android.ui.history.ExerciseHistory
import com.example.zpi_android.ui.testing.*
import io.mockk.every
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainScreenViewModelTest {
    @get:Rule val main = ViewModelTestRule()
    private val fixtures = FrontendFixtures()
    private fun model() = main.keep(MainScreenViewModel(ExerciseHistory(fixtures.exerciseRepository), fixtures.templateRepository, fixtures.auth, fixtures.sensors))

    @Test fun combinesHistoryAccountTemplatesAndConnectedSensors() = runTest {
        val training = testExercise()
        fixtures.exercises.value = listOf(training, testExercise("empty").copy(result = null, countedSets = 0))
        fixtures.templates.value = listOf(testTemplate())
        fixtures.connections.value = hashMapOf("a" to DEVICE_STATE_CONNECTED, "b" to DEVICE_STATE_CONNECTING)
        val vm = model()
        observe(vm.uiState)
        vm.onUserNameChanged("  Mateusz  ")
        runCurrent()
        assertFalse(vm.uiState.value.isLoading)
        assertEquals(training, vm.uiState.value.lastTraining)
        assertEquals(1, vm.uiState.value.week.trainings)
        assertEquals(1, vm.uiState.value.connectedDevices)
        assertEquals("Mateusz", vm.uiState.value.name)
        assertEquals("template", vm.uiState.value.quickStart.single().template.id)
        assertTrue(vm.uiState.value.isSignedIn)
        fixtures.user.value = null
        fixtures.connections.value = hashMapOf()
        runCurrent()
        assertFalse(vm.uiState.value.isSignedIn)
        assertEquals(0, vm.uiState.value.connectedDevices)
    }

    @Test fun optionalTemplateFailureKeepsHistoryVisible() = runTest {
        fixtures.exercises.value = listOf(testExercise())
        every { fixtures.templateRepository.observeAvailable() } returns flow { throw IllegalStateException("templates") }
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertNotNull(vm.uiState.value.lastTraining)
        assertTrue(vm.uiState.value.quickStart.isEmpty())
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test fun historyFailureIsVisibleAndDismissible() = runTest {
        every { fixtures.exerciseRepository.observeAll() } returns flow { throw IllegalStateException("history") }
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.errorMessage!!.contains("history"))
        vm.dismissError()
        runCurrent()
        assertNull(vm.uiState.value.errorMessage)
    }
}
