package com.example.zpi_android.ui.exercise.summary

import androidx.lifecycle.SavedStateHandle
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.SetCharts
import com.example.zpi_android.ui.common.NavArgs
import com.example.zpi_android.ui.history.ExerciseHistory
import com.example.zpi_android.ui.testing.*
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExerciseSummaryViewModelTest {
    @get:Rule val main = ViewModelTestRule()
    private val fixtures = FrontendFixtures()
    private fun model(set: Any? = null) = main.keep(ExerciseSummaryViewModel(
        SavedStateHandle(mapOf(NavArgs.EXERCISE_ID to "exercise", NavArgs.SET_NUMBER to set)),
        ExerciseHistory(fixtures.exerciseRepository), fixtures.templateRepository, fixtures.exerciseData,
    ))

    @Test fun loadsSavedResultAndSelectedSetWithCharts() = runTest {
        fixtures.entry.value = testExercise()
        fixtures.templates.value = listOf(testTemplate())
        val charts = ExerciseCharts(sets = listOf(SetCharts(1)))
        coEvery { fixtures.exerciseData.getByExerciseId("exercise") } returns ExerciseData("data", "exercise", charts)
        val vm = model("1")
        assertTrue(vm.uiState.value.isLoading)
        observe(vm.uiState)
        runCurrent()
        assertEquals(5, vm.uiState.value.selectedSet!!.effectiveReps)
        assertEquals(400.0, vm.uiState.value.totals!!.totalVolumeKg!!, 0.0)
        assertEquals(charts, vm.uiState.value.charts)
        assertFalse(vm.uiState.value.templateDeleted)
    }

    @Test fun summaryKeepsSnapshotWhenTemplateWasDeletedAndSkipsChartLoad() = runTest {
        fixtures.entry.value = testExercise()
        val vm = model("invalid")
        observe(vm.uiState)
        runCurrent()
        assertTrue(vm.uiState.value.templateDeleted)
        assertNotNull(vm.uiState.value.result)
        assertNull(vm.uiState.value.selectedSet)
        coVerify(exactly = 0) { fixtures.exerciseData.getByExerciseId(any()) }
    }

    @Test fun missingExerciseAndUnknownSetDoNotWriteCorrections() = runTest {
        val vm = model(99)
        vm.correctSet(1, 5, 80.0)
        observe(vm.uiState)
        runCurrent()
        assertTrue(vm.uiState.value.notFound)
        fixtures.entry.value = testExercise()
        runCurrent()
        assertNull(vm.uiState.value.selectedSet)
        vm.correctSet(99, 5, 80.0)
        coVerify(exactly = 0) { fixtures.exerciseRepository.updateResult(any(), any()) }
    }

    @Test fun validatesCorrectionBoundsAndCanResetManualValues() = runTest {
        fixtures.entry.value = testExercise()
        val vm = model(1)
        observe(vm.uiState)
        runCurrent()
        for ((reps, weight) in listOf(-1 to 80.0, 1000 to 80.0, 5 to -0.1, 5 to 1000.0, 5 to Double.NaN)) {
            vm.correctSet(1, reps, weight)
            runCurrent()
            assertNotNull(vm.uiState.value.message)
            vm.dismissMessage()
            runCurrent()
            assertNull(vm.uiState.value.message)
        }
        coVerify(exactly = 0) { fixtures.exerciseRepository.updateResult(any(), any()) }
        val result = slot<ExerciseResult>()
        coEvery { fixtures.exerciseRepository.updateResult("exercise", capture(result)) } returns Unit
        vm.correctSet(1, 0, 999.0)
        runCurrent()
        assertEquals(0, result.captured.sets.single().correctedReps)
        assertEquals(999.0, result.captured.sets.single().correctedWeightKg!!, 0.0)
        vm.correctSet(1, null, null)
        runCurrent()
        assertNull(result.captured.sets.single().correctedReps)
        assertNull(result.captured.sets.single().correctedWeightKg)
    }

    @Test fun saveFailurePreservesOriginalResultAndDisplaysMessage() = runTest {
        val original = testExercise()
        fixtures.entry.value = original
        coEvery { fixtures.exerciseRepository.updateResult(any(), any()) } throws IllegalStateException("save")
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        vm.correctSet(1, 3, 60.0)
        runCurrent()
        assertEquals(original.result, vm.uiState.value.result)
        assertTrue(vm.uiState.value.message!!.contains("save"))
    }

    @Test fun optionalChartFailureKeepsSetSummaryAvailable() = runTest {
        fixtures.entry.value = testExercise()
        coEvery { fixtures.exerciseData.getByExerciseId(any()) } throws IllegalStateException("charts")
        val vm = model(1)
        observe(vm.uiState)
        runCurrent()
        assertNotNull(vm.uiState.value.selectedSet)
        assertNull(vm.uiState.value.charts)
    }

    @Test fun observesReadFailureAsMessage() = runTest {
        every { fixtures.exerciseRepository.observeById(any()) } returns flow { throw IllegalStateException("read") }
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.message!!.contains("read"))
    }

    @Test fun templateReadFailureProducesErrorState() = runTest {
        fixtures.entry.value = testExercise()
        coEvery { fixtures.templateRepository.getById(any()) } throws IllegalStateException("template")
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.message!!.contains("template"))
    }
}
