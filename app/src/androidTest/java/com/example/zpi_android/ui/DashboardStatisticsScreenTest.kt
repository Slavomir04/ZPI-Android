package com.example.zpi_android.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.example.zpi_android.ui.mainscreen.*
import com.example.zpi_android.ui.statistics.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DashboardStatisticsScreenTest : ScreenTest() {
    @Test fun dashboardLinksAndAccountMenu() {
        val state = mutableStateOf(MainScreenUiState(name = "Anna", isLoading = false, isSignedIn = true,
            connectedDevices = 2, week = WeekSummary(1, 2, 640.0, true), lastTraining = ScreenFixtures.exercise,
            quickStart = listOf(ScreenFixtures.item()), errorMessage = "Błąd danych"))
        val calls = mutableListOf<String>()
        content { MainScreen(state.value, AccountInfo("anna@example.com", false), MainScreenActions(
            { calls += "logout" }, { calls += "templates" }, { calls += "devices" }, { calls += "history" },
            { calls += "stats" }, { calls += "exercise:$it" }, { id, _ -> calls += "start:$id" }), { calls += "dismiss" }) }
        text("Dzień dobry, Anna").assertExists()
        click("OK")
        click("Treningi w tym tygodniu")
        click("Połączone moduły")
        description("Rozpocznij: Martwy ciąg").performScrollTo().performClick()
        click("Wszystkie szablony")
        click("Połącz urządzenia")
        click("Trening testowy")
        click("Cała historia")
        description("Konto").performScrollTo().performClick()
        text("anna@example.com").assertIsDisplayed()
        click("Wyloguj się")
        compose.runOnIdle {
            assertEquals(listOf("dismiss", "stats", "devices", "start:template", "templates", "devices", "exercise:exercise", "history", "logout"), calls)
            state.value = MainScreenUiState(isLoading = false, isSignedIn = true)
        }
        reveal("Brak zapisanych treningów").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(isLoading = true) }
        loading().assertExists()
    }

    @Test fun statisticsRangeSelectionEmptyStatesAndProgressCharts() {
        val state = mutableStateOf(StatisticsUiState(isLoading = false))
        var selected = ""
        var dismissed = false
        content { StatisticsScreen(state.value, { state.value = state.value.copy(range = it) }, { selected = it }, { dismissed = true }) }
        text("Brak danych do statystyk").assertExists()
        click("90 dni")
        compose.runOnIdle { assertEquals(StatsRange.DAYS_90, state.value.range); state.value = state.value.copy(hasAnyTraining = true) }
        text("Brak treningów w tym zakresie").assertExists()
        click("Całość")
        compose.runOnIdle {
            state.value = state.value.copy(errorMessage = "Błąd statystyk",
                overview = StatsOverview(2, 4, 16, 1280.0, listOf(WeekBucket(LocalDate.of(2026, 9, 21), 2, 1280.0)), true),
                templates = listOf(TemplateOption("template", "Martwy ciąg", 2, ScreenFixtures.time)), selectedTemplateId = "template",
                progress = TemplateProgress("template", "Martwy ciąg", ScreenFixtures.settings,
                    listOf(ProgressPoint("a", ScreenFixtures.time, 80.0, 640.0, 8, 92.5),
                        ProgressPoint("b", ScreenFixtures.time + 86400000, 90.0, 720.0, 8, 95.0)),
                    90.0, 720.0, 12.5, true, true))
        }
        click("OK")
        reveal("Treningi w tygodniach").assertIsDisplayed()
        click("Martwy ciąg · 2")
        reveal("Podniesiony ciężar na trening").assertIsDisplayed()
        reveal("Powtórzenia na trening").assertIsDisplayed()
        reveal("Średnia symetria").assertIsDisplayed()
        compose.runOnIdle { assertEquals("template", selected); assertTrue(dismissed); state.value = state.value.copy(isLoading = true) }
        loading().assertExists()
    }
}
