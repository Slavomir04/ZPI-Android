package com.example.zpi_android.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.ui.history.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HistoryScreenTest : ScreenTest() {
    @Test fun loadingEmptySearchAndErrorStates() {
        val state = mutableStateOf(HistoryUiState())
        var dismissed = false
        content { HistoryScreen(state.value, { state.value = state.value.copy(query = it) }, {}, {}, { dismissed = true }) }
        loading().assertExists()
        compose.runOnIdle { state.value = state.value.copy(isLoading = false) }
        reveal("Brak zapisanych treningów").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(totalCount = 2, errorMessage = "Błąd historii") }
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("brak")
        reveal("Brak wyników").assertIsDisplayed()
        click("OK")
        compose.runOnIdle { assertTrue(dismissed) }
        description("Wyczyść wyszukiwanie").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("", state.value.query) }
    }

    @Test fun opensSavedTrainingAndRequestsNextPageNearListEnd() {
        val entries = listOf(ScreenFixtures.exercise.copy(status = Exercise.Status.IN_PROGRESS,
            result = ScreenFixtures.result.copy(simulated = true)), ScreenFixtures.exercise.copy(id = "empty", name = "Bez analizy", result = null))
        val state = mutableStateOf(HistoryUiState(isLoading = false, hasMore = true, totalCount = 3, thisWeekCount = 2,
            unavailableTemplateIds = setOf("template"), days = listOf(HistoryDay(LocalDate.of(2026, 9, 22), "Dziś", entries))))
        var opened = ""
        var loads = 0
        content { HistoryScreen(state.value, {}, { opened = it }, { loads++ }, {}) }
        click("Trening testowy")
        compose.runOnIdle { assertEquals("exercise", opened) }
        reveal("Bez analizy").assertIsDisplayed()
        reveal("Zapisany bez wyników analizy").assertIsDisplayed()
        compose.runOnIdle { assertTrue(loads > 0); state.value = state.value.copy(isLoadingMore = true) }
        loading().assertExists()
    }
}
