package com.example.zpi_android.ui.exercise

import com.example.zpi_android.ui.testing.*
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExerciseTemplatesViewModelTest {
    @get:Rule val main = ViewModelTestRule()
    private val fixtures = FrontendFixtures()
    private fun model() = main.keep(ExerciseTemplatesViewModel(fixtures.templateRepository, fixtures.exerciseRepository, fixtures.auth))

    @Test fun sortsByUsageFiltersPolishNamesAndTracksOwnership() = runTest {
        fixtures.templates.value = listOf(testTemplate("a", name = "Przysiad"), testTemplate("b", null, "Wiosłowanie"))
        fixtures.exercises.value = listOf(testExercise(templateId = "b"))
        val vm = model()
        assertTrue(vm.uiState.value.isLoading)
        observe(vm.uiState)
        runCurrent()
        assertEquals(listOf("b", "a"), vm.uiState.value.items.map { it.template.id })
        assertFalse(vm.uiState.value.items.first().isOwned)
        assertTrue(vm.uiState.value.items.last().isOwned)
        vm.onQueryChange(" WIOSLO ")
        runCurrent()
        assertEquals(listOf("b"), vm.uiState.value.items.map { it.template.id })
        assertEquals(2, vm.uiState.value.totalCount)
        fixtures.user.value = null
        runCurrent()
        assertFalse(vm.uiState.value.isSignedIn)
        vm.onQueryChange("a".repeat(100))
        runCurrent()
        assertEquals(60, vm.uiState.value.query.length)
    }

    @Test fun historyFailureDoesNotHideTemplates() = runTest {
        fixtures.templates.value = listOf(testTemplate())
        every { fixtures.exerciseRepository.observeAll() } returns flow { throw IllegalStateException("history") }
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertEquals(1, vm.uiState.value.items.size)
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test fun templateLoadFailureEndsLoadingAndCanBeDismissed() = runTest {
        every { fixtures.templateRepository.observeAvailable() } returns flow { throw IllegalStateException("offline") }
        val vm = model()
        observe(vm.uiState)
        runCurrent()
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.errorMessage!!.contains("offline"))
        vm.dismissError()
        runCurrent()
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test fun deleteDelegatesToRepositoryAndReportsFailure() = runTest {
        val vm = model()
        observe(vm.uiState)
        vm.deleteTemplate("ok")
        runCurrent()
        coVerify(exactly = 1) { fixtures.templateRepository.deleteById("ok") }
        coEvery { fixtures.templateRepository.deleteById("broken") } throws IllegalStateException("delete")
        vm.deleteTemplate("broken")
        runCurrent()
        assertTrue(vm.uiState.value.errorMessage!!.contains("delete"))
    }
}
