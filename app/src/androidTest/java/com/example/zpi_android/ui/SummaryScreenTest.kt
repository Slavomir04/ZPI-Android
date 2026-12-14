package com.example.zpi_android.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.example.zpi_android.domain.exercise.*
import com.example.zpi_android.ui.exercise.summary.*
import org.junit.Assert.*
import org.junit.Test

class SummaryScreenTest : ScreenTest() {
    @Test fun summaryLoadingMissingAndEmptyStates() {
        val state = mutableStateOf(ExerciseSummaryUiState())
        var dismissed = false
        content { ExerciseSummaryScreen(state.value, {}, {}, { dismissed = true }) }
        loading().assertExists()
        compose.runOnIdle { state.value = state.value.copy(isLoading = false, notFound = true) }
        text("Nie znaleziono ćwiczenia").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(notFound = false, message = "Brak połączenia") }
        text("Brak wyników").assertExists()
        click("OK")
        compose.runOnIdle { assertTrue(dismissed) }
    }

    @Test fun exerciseTotalsChartsAndSetNavigation() {
        var selected = 0
        content { ExerciseSummaryScreen(ExerciseSummaryUiState(isLoading = false, name = "Trening testowy",
            startedAtEpochMs = ScreenFixtures.time, result = ScreenFixtures.result, isSimulated = true,
            templateDeleted = true, status = Exercise.Status.IN_PROGRESS), {}, { selected = it }, {}) }
        text("Trening testowy").assertExists()
        reveal("Powtórzenia w seriach").assertIsDisplayed()
        reveal("Średnia prędkość w seriach").assertIsDisplayed()
        reveal("Podniesiony ciężar w seriach").assertIsDisplayed()
        reveal("Średnia symetria w seriach").assertIsDisplayed()
        reveal("Sprawdź powtórzenia: wykryto 3, plan 5").assertIsDisplayed()
        click("Seria 2")
        compose.runOnIdle { assertEquals(2, selected) }
    }

    @Test fun setMismatchChoicesManualCorrectionAndRestore() {
        val state = mutableStateOf(ExerciseSummaryUiState(isLoading = false, name = "Trening", result = ScreenFixtures.result, selectedSetNumber = 2))
        val corrections = mutableListOf<Triple<Int, Int?, Double?>>()
        content { SetSummaryScreen(state.value, {}, { n, reps, weight -> corrections += Triple(n, reps, weight) }, {}) }
        compose.onNode(hasText("z planu") and hasClickAction()).performScrollTo().performClick()
        click("wykryte")
        click("+")
        click("−")
        click("Zapisz")
        reveal("Symetria powtórzeń").assertIsDisplayed()
        reveal("Korekta serii").assertIsDisplayed()
        text("Zapisz korektę").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("Powtórzenia")).performScrollTo().performTextInput("7")
        compose.onNode(hasSetTextAction() and hasText("Ciężar (kg)")).performScrollTo().performTextInput("1000")
        text("Zapisz korektę").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("Ciężar (kg)")).performTextReplacement("82,5")
        click("Zapisz korektę")
        compose.runOnIdle {
            assertEquals(listOf(Triple(2, 5, null), Triple(2, 3, null), Triple(2, 5, null), Triple(2, 7, 82.5)), corrections)
            state.value = state.value.copy(result = ScreenFixtures.result.copy(sets = listOf(ScreenFixtures.result.sets[1].copy(correctedReps = 7, correctedWeightKg = 82.5))))
        }
        click("Przywróć wykryte")
        compose.runOnIdle { assertEquals(Triple<Int, Int?, Double?>(2, null, null), corrections.last())
            state.value = state.value.copy(selectedSetNumber = 99) }
        reveal("Nie znaleziono serii").assertIsDisplayed()
    }

    @Test fun setShowsRecordedMotionChartsAndLegacyTrace() {
        val times = listOf(0, 500, 1000, 1500, 2000, 2500)
        val values = listOf(0f, 0.6f, 0.9f, -0.5f, -0.8f, 0f)
        val chart = ChartData(timesMs = times, series = listOf(ChartValues(ChartKeys.VELOCITY, values)))
        val state = mutableStateOf(ExerciseSummaryUiState(isLoading = false, result = ScreenFixtures.result,
            selectedSetNumber = 1, charts = ExerciseCharts(sets = listOf(SetCharts(1, velocity = chart, acceleration = chart)))))
        content { SetSummaryScreen(state.value, {}, { _, _, _ -> }, {}) }
        reveal("Prędkość sztangi").assertIsDisplayed()
        reveal("Przyspieszenie sztangi").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(charts = null, result = ScreenFixtures.result.copy(sets = listOf(
            ScreenFixtures.result.sets[0].copy(trace = TraceRecord(500, left = values, right = values, combined = values)))) ) }
        reveal("Przebieg przyspieszenia").assertIsDisplayed()
    }
}
