package com.example.zpi_android.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.example.zpi_android.ui.exercise.editor.*
import com.example.zpi_android.ui.exercise.editor.TemplateEditorAction.*
import org.junit.Assert.*
import org.junit.Test

class EditorScreenTest : ScreenTest() {
    @Test fun editsFieldsAndDispatchesSettingsAndSaveActions() {
        val state = mutableStateOf(TemplateEditorUiState(sets = listOf(SetDraft(1), SetDraft(2)),
            pauseTracking = true, symmetryTracking = true, repCounting = false, preservedStepCount = 1))
        val actions = mutableListOf<TemplateEditorAction>()
        content { TemplateEditorScreen(state.value, { actions += it }, {}) }
        listOf("Trening", "Opis", "5", "80").forEachIndexed { index, value ->
            compose.onAllNodes(hasSetTextAction())[index].performScrollTo().performTextInput(value)
        }
        compose.onAllNodesWithText("×")[0].performScrollTo().performClick()
        click("+ Dodaj serię")
        click("Prędkość i dynamika ruchu")
        click("Liczenie powtórzeń")
        click("Pomiar czasu pauzy")
        click("Powiadomienie dźwiękowe")
        click("Pomiar symetrii")
        click("10 s")
        click("Sygnały dźwiękowe")
        click("Zapisz szablon")
        compose.runOnIdle {
            assertTrue(actions.containsAll(listOf(NameChanged("Trening"), DescriptionChanged("Opis"), RepsChanged(1, "5"),
                WeightChanged(1, "80"), RemoveSet(1), AddSet, MovementDynamicsToggled(false), RepCountingToggled(true),
                PauseTrackingToggled(false), PauseSoundToggled(false), SymmetryTrackingToggled(false), PrepCountdownChanged(10),
                PreparationSoundsToggled(false), Save)))
            state.value = state.value.copy(mode = EditorMode.COPY, isSignedIn = false)
        }
        reveal("Zapisz kopię").assertIsNotEnabled()
        compose.runOnIdle { state.value = state.value.copy(mode = EditorMode.EDIT, isSignedIn = true, isSaving = true) }
        loading().assertExists()
    }

    @Test fun showsValidationErrorsAndDismissesSaveFailure() {
        val state = TemplateEditorUiState(sets = listOf(SetDraft(1, repsError = true, weightError = true)),
            nameError = "Podaj nazwę", pauseTracking = true, pauseThresholdError = "Niepoprawny próg",
            measurementError = "Wybierz parametr", saveError = "Zapis nieudany")
        var dismissed = false
        content { TemplateEditorScreen(state, { if (it == DismissSaveError) dismissed = true }, {}) }
        reveal("Podaj nazwę").assertIsDisplayed()
        reveal("Popraw zaznaczone pola: powtórzenia 1–999, ciężar 0–999 kg.").assertIsDisplayed()
        reveal("Niepoprawny próg").assertIsDisplayed()
        reveal("Wybierz parametr").assertIsDisplayed()
        click("OK")
        compose.runOnIdle { assertTrue(dismissed) }
    }

    @Test fun loadingAndMissingTemplateAllowReturn() {
        val state = mutableStateOf(TemplateEditorUiState(isLoading = true))
        var returned = false
        content { TemplateEditorScreen(state.value, {}, { returned = true }) }
        loading().assertExists()
        compose.runOnIdle { state.value = state.value.copy(isLoading = false, notFound = true) }
        text("Nie znaleziono szablonu").assertIsDisplayed()
        click("Wróć")
        compose.runOnIdle { assertTrue(returned) }
    }
}
