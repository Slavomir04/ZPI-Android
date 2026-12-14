package com.example.zpi_android.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.example.zpi_android.ui.exercise.*
import org.junit.Assert.*
import org.junit.Test

class TemplatesScreenTest : ScreenTest() {
    @Test fun ownedTemplateActionsRequireDeleteConfirmation() {
        val actions = mutableListOf<String>()
        content { ExerciseTemplatesScreen(ExerciseTemplatesUiState(isLoading = false, isSignedIn = true,
            items = listOf(ScreenFixtures.item()), totalCount = 1), { actions += "add" }, {},
            { actions += "edit:$it" }, { actions += "copy:$it" }, { actions += "delete:$it" },
            { actions += "start:${it.template.id}" }, {}) }
        click("+ Dodaj szablon")
        reveal("Martwy ciąg").assertIsDisplayed()
        description("Edytuj szablon").performClick()
        description("Rozpocznij ćwiczenie").performClick()
        description("Usuń szablon").performClick()
        text("Usunąć szablon?").assertIsDisplayed()
        click("Anuluj")
        compose.runOnIdle { assertFalse(actions.any { it.startsWith("delete") }) }
        description("Usuń szablon").performClick()
        click("Usuń")
        text("Usunąć szablon?").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("add", "edit:template", "start:template", "delete:template"), actions) }
    }

    @Test fun sharedTemplateCanBeCopiedButNotStartedOrEdited() {
        var copied = ""
        content { ExerciseTemplatesScreen(ExerciseTemplatesUiState(isLoading = false, isSignedIn = true,
            items = listOf(ScreenFixtures.item(false)), totalCount = 1), {}, {}, {}, { copied = it }, {}, {}, {}) }
        reveal("Martwy ciąg")
        description("Edytuj szablon").assertDoesNotExist()
        description("Usuń szablon").assertDoesNotExist()
        description("Rozpocznij ćwiczenie").assertIsNotEnabled()
        description("Utwórz własną kopię").performClick()
        compose.runOnIdle { assertEquals("template", copied) }
    }

    @Test fun emptySearchLoadingAndSignedOutStates() {
        val state = mutableStateOf(ExerciseTemplatesUiState(isLoading = false, errorMessage = "Błąd listy"))
        var dismissed = false
        content { ExerciseTemplatesScreen(state.value, {}, { state.value = state.value.copy(query = it) }, {}, {}, {}, {}, { dismissed = true }) }
        text("+ Dodaj szablon").assertIsNotEnabled()
        reveal("Brak szablonów ćwiczeń").assertIsDisplayed()
        click("OK")
        compose.runOnIdle { assertTrue(dismissed); state.value = state.value.copy(isSignedIn = true, totalCount = 1, errorMessage = null) }
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("brak")
        reveal("Brak wyników").assertIsDisplayed()
        description("Wyczyść wyszukiwanie").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("", state.value.query); state.value = state.value.copy(isLoading = true) }
        loading().assertExists()
    }
}
