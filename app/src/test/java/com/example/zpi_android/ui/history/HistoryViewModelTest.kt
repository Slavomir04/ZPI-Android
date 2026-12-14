package com.example.zpi_android.ui.history

import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.ui.testing.*
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    @get:Rule val main = ViewModelTestRule()
    private val fixtures = FrontendFixtures()
    private val counts = MutableStateFlow(ExerciseHistoryCounts(11, 3))
    private val history = mockk<ExerciseHistory> {
        every { observeCounts(any()) } returns counts
        every { observePage(any(), any(), any()) } returns flowOf(Page(emptyList(), 10, 0, 0))
    }
    private fun model() = main.keep(HistoryViewModel(history, fixtures.templateRepository))

    @Test fun appendsPagesDeduplicatesAndResetsPaginationForNewQuery() = runTest {
        val firstEntries = (1..10).map { testExercise("$it") }
        val nextPage = MutableSharedFlow<Page<Exercise>>(replay = 1)
        fixtures.templates.value = listOf(testTemplate())
        every { history.observePage(10, 0, "") } returns flowOf(Page(firstEntries, 10, 0, 12))
        every { history.observePage(10, 10, "") } returns nextPage
        val vm = model()
        vm.loadNextPage()
        observe(vm.uiState)
        runCurrent()
        assertEquals(10, vm.uiState.value.days.flatMap { it.entries }.size)
        assertEquals(11, vm.uiState.value.totalCount)
        assertEquals(3, vm.uiState.value.thisWeekCount)
        assertTrue(vm.uiState.value.hasMore)
        vm.loadNextPage()
        runCurrent()
        assertTrue(vm.uiState.value.isLoadingMore)
        vm.loadNextPage()
        runCurrent()
        verify(exactly = 0) { history.observePage(10, 20, any()) }
        nextPage.emit(Page(listOf(firstEntries.last(), testExercise("11")), 10, 10, 12))
        runCurrent()
        assertEquals(11, vm.uiState.value.days.flatMap { it.entries }.size)
        assertFalse(vm.uiState.value.hasMore)
        assertFalse(vm.uiState.value.isLoadingMore)
        vm.onQueryChange("empty")
        runCurrent()
        assertTrue(vm.uiState.value.days.isEmpty())
        assertEquals("empty", vm.uiState.value.query)
        verify(exactly = 1) { history.observePage(10, 0, "empty") }
        verify(exactly = 0) { history.observePage(10, 10, "empty") }
    }

    @Test fun marksUnavailableTemplatesWhileKeepingSavedHistory() = runTest {
        every { history.observePage(any(), any(), any()) } returns flowOf(Page(listOf(testExercise()), 10, 0, 1))
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertEquals(setOf("template"), vm.uiState.value.unavailableTemplateIds)
        assertEquals(1, vm.uiState.value.days.single().entries.size)
    }

    @Test fun pageErrorEndsLoadingAndCanBeDismissed() = runTest {
        every { history.observePage(any(), any(), any()) } returns flow { throw IllegalStateException("page") }
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.errorMessage!!.contains("page"))
        vm.dismissError()
        runCurrent()
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test fun countErrorFallsBackToZero() = runTest {
        every { history.observeCounts(any()) } returns flow { throw IllegalStateException("count") }
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertEquals(0, vm.uiState.value.totalCount)
        assertEquals(0, vm.uiState.value.thisWeekCount)
        assertTrue(vm.uiState.value.errorMessage!!.contains("count"))
    }

    @Test fun templateLookupFailureProducesErrorState() = runTest {
        coEvery { fixtures.templateRepository.get(any<List<String>>()) } throws IllegalStateException("templates")
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.errorMessage!!.contains("templates"))
    }
}
