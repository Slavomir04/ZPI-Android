package com.example.zpi_android.ui.exercise.editor

import androidx.lifecycle.SavedStateHandle
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.ui.common.NavArgs
import com.example.zpi_android.ui.exercise.editor.TemplateEditorAction.*
import com.example.zpi_android.ui.testing.*
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TemplateEditorValidationTest {
    @get:Rule val main = ViewModelTestRule()
    private val fixtures = FrontendFixtures()
    private fun model(id: String? = null, copy: Boolean = false) = main.keep(TemplateEditorViewModel(
        SavedStateHandle(mapOf(NavArgs.TEMPLATE_ID to id, NavArgs.COPY to copy)), fixtures.templateRepository, fixtures.auth))

    @Test fun sanitizesFieldsAndLimitsNumberOfSets() = runTest {
        val vm = model()
        val key = vm.uiState.value.sets.single().key
        vm.onAction(NameChanged("a".repeat(70)))
        vm.onAction(DescriptionChanged("b".repeat(210)))
        vm.onAction(RepsChanged(key, "a12345"))
        vm.onAction(WeightChanged(key, "x12,3.4567"))
        assertEquals(60, vm.uiState.value.name.length)
        assertEquals(200, vm.uiState.value.description.length)
        assertEquals("123", vm.uiState.value.sets.single().reps)
        assertEquals("12,345", vm.uiState.value.sets.single().weight)
        vm.onAction(RemoveSet(key))
        assertEquals(1, vm.uiState.value.sets.size)
        repeat(25) { vm.onAction(AddSet) }
        assertEquals(20, vm.uiState.value.sets.size)
        assertFalse(vm.uiState.value.canAddSet)
        assertEquals(20, vm.uiState.value.sets.map { it.key }.distinct().size)
        assertTrue(vm.uiState.value.sets.all { it.reps == "123" && it.weight == "12,345" })
        vm.onAction(RemoveSet(key))
        assertEquals(19, vm.uiState.value.sets.size)
    }

    @Test fun rejectsInvalidFormAndClearsErrorsWhenCorrected() = runTest {
        val vm = model()
        val key = vm.uiState.value.sets.single().key
        vm.onAction(RepsChanged(key, "0"))
        vm.onAction(WeightChanged(key, "1000"))
        vm.onAction(PauseTrackingToggled(true))
        vm.onAction(PauseThresholdChanged("0"))
        vm.onAction(Save)
        assertNotNull(vm.uiState.value.nameError)
        assertTrue(vm.uiState.value.hasSetErrors)
        assertNotNull(vm.uiState.value.pauseThresholdError)
        coVerify(exactly = 0) { fixtures.templateRepository.upsert(any()) }
        vm.onAction(NameChanged("  Trening  "))
        vm.onAction(RepsChanged(key, "999"))
        vm.onAction(WeightChanged(key, "999"))
        vm.onAction(PauseThresholdChanged("5"))
        assertNull(vm.uiState.value.nameError)
        assertFalse(vm.uiState.value.hasSetErrors)
        assertNull(vm.uiState.value.pauseThresholdError)
        vm.onAction(Save)
        runCurrent()
        assertTrue(vm.uiState.value.isSaved)
        coVerify { fixtures.templateRepository.upsert(match { it.name == "Trening" && it.trainingPlan().sets.single().reps == 999 }) }
    }

    @Test fun requiresMeasurementAndAuthentication() = runTest {
        val vm = model()
        vm.onAction(NameChanged("Trening"))
        vm.onAction(MovementDynamicsToggled(false))
        vm.onAction(RepCountingToggled(false))
        vm.onAction(Save)
        assertNotNull(vm.uiState.value.measurementError)
        vm.onAction(SymmetryTrackingToggled(true))
        assertEquals(2, vm.uiState.value.requiredModules)
        assertNull(vm.uiState.value.measurementError)
        fixtures.user.value = null
        runCurrent()
        vm.onAction(Save)
        assertFalse(vm.uiState.value.isSignedIn)
        assertNotNull(vm.uiState.value.saveError)
        vm.onAction(DismissSaveError)
        assertNull(vm.uiState.value.saveError)
        coVerify(exactly = 0) { fixtures.templateRepository.upsert(any()) }
    }

    @Test fun savesNewTemplateSettingsAndDecimalWeight() = runTest {
        val vm = model()
        vm.onAction(NameChanged("Trening"))
        vm.onAction(DescriptionChanged("  Opis  "))
        vm.onAction(WeightChanged(vm.uiState.value.sets.single().key, "62,5"))
        vm.onAction(PauseTrackingToggled(true))
        vm.onAction(PauseThresholdChanged("3s"))
        vm.onAction(PauseSoundToggled(false))
        vm.onAction(PreparationSoundsToggled(false))
        vm.onAction(PrepCountdownChanged(10))
        val saved = slot<ExerciseTemplate>()
        coEvery { fixtures.templateRepository.upsert(capture(saved)) } just Runs
        vm.onAction(Save)
        runCurrent()
        assertTrue(vm.uiState.value.isSaved)
        assertEquals("user", saved.captured.userId)
        assertEquals("Opis", saved.captured.description)
        val plan = saved.captured.trainingPlan()
        assertEquals(62.5, plan.sets.single().weightKg!!, 0.0)
        assertNull(plan.sets.single().reps)
        assertEquals(3000, plan.settings.pauseThresholdMillis)
        assertEquals(10, plan.settings.prepCountdownSeconds)
        assertFalse(plan.settings.preparationSounds)
        assertFalse(plan.settings.pauseSoundAlert)
    }

    @Test fun foreignTemplateBecomesOwnCopy() = runTest {
        val source = testTemplate(userId = "other")
        fixtures.templates.value = listOf(source)
        val vm = model(source.id)
        runCurrent()
        assertEquals(EditorMode.COPY, vm.uiState.value.mode)
        vm.onAction(Save)
        runCurrent()
        coVerify { fixtures.templateRepository.upsert(match { it.id != source.id && it.userId == "user" && it.name.endsWith("(kopia)") }) }
    }

    @Test fun missingOrFailedLoadCannotOverwriteTemplate() = runTest {
        coEvery { fixtures.templateRepository.getById("failed") } throws IllegalStateException("offline")
        for (id in listOf("missing", "failed")) {
            val vm = model(id)
            vm.onAction(Save)
            runCurrent()
            assertTrue(vm.uiState.value.notFound)
            assertFalse(vm.uiState.value.isLoading)
            vm.onAction(Save)
        }
        coVerify(exactly = 0) { fixtures.templateRepository.upsert(any()) }
    }

    @Test fun blocksDuplicateSaveAndAllowsRetryAfterFailure() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { fixtures.templateRepository.upsert(any()) } coAnswers { gate.await(); error("offline") }
        val vm = model()
        vm.onAction(NameChanged("Trening"))
        vm.onAction(Save)
        vm.onAction(Save)
        runCurrent()
        assertTrue(vm.uiState.value.isSaving)
        coVerify(exactly = 1) { fixtures.templateRepository.upsert(any()) }
        gate.complete(Unit)
        runCurrent()
        assertFalse(vm.uiState.value.isSaving)
        assertNotNull(vm.uiState.value.saveError)
        coEvery { fixtures.templateRepository.upsert(any()) } just Runs
        vm.onAction(Save)
        runCurrent()
        assertTrue(vm.uiState.value.isSaved)
        assertNull(vm.uiState.value.saveError)
    }
}
