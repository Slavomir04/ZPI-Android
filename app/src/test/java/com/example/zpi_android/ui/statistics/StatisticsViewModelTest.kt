package com.example.zpi_android.ui.statistics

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
class StatisticsViewModelTest {
    @get:Rule val main = ViewModelTestRule()
    private val fixtures = FrontendFixtures()
    private fun model() = main.keep(StatisticsViewModel(ExerciseHistory(fixtures.exerciseRepository)))

    @Test fun loadsOverviewAndChangesSelectedTemplate() = runTest {
        val now = System.currentTimeMillis()
        fixtures.exercises.value = listOf(testExercise("new", "a", now), testExercise("old", "b", now - 1000))
        val vm = model()
        assertTrue(vm.uiState.value.isLoading)
        observe(vm.uiState)
        runCurrent()
        assertEquals(2, vm.uiState.value.overview!!.trainings)
        assertEquals(800.0, vm.uiState.value.overview!!.volumeKg!!, 0.0)
        assertEquals("a", vm.uiState.value.selectedTemplateId)
        vm.selectTemplate("b")
        runCurrent()
        assertEquals(listOf("old"), vm.uiState.value.progress!!.points.map { it.exerciseId })
        vm.selectTemplate("missing")
        runCurrent()
        assertEquals("a", vm.uiState.value.selectedTemplateId)
    }

    @Test fun distinguishesNoHistoryFromHistoryOutsideRange() = runTest {
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertFalse(vm.uiState.value.hasAnyTraining)
        fixtures.exercises.value = listOf(testExercise(startedAtMs = System.currentTimeMillis() - 100L * 86_400_000))
        runCurrent()
        assertTrue(vm.uiState.value.hasAnyTraining)
        assertNull(vm.uiState.value.overview)
        assertNull(vm.uiState.value.progress)
        vm.selectRange(StatsRange.ALL)
        runCurrent()
        assertEquals(1, vm.uiState.value.overview!!.trainings)
        vm.selectRange(StatsRange.DAYS_90)
        runCurrent()
        assertNull(vm.uiState.value.overview)
    }

    @Test fun reportsLoadErrorAndAllowsDismissal() = runTest {
        every { fixtures.exerciseRepository.observeAll() } returns flow { throw IllegalStateException("database") }
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.errorMessage!!.contains("database"))
        vm.dismissError()
        runCurrent()
        assertNull(vm.uiState.value.errorMessage)
    }
}
