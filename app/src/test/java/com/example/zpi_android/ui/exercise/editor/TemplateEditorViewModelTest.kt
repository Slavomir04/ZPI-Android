package com.example.zpi_android.ui.exercise.editor

import androidx.lifecycle.SavedStateHandle
import com.example.zpi_android.domain.auth.AuthState
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.auth.SignUpOutcome
import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.common.PageRequest
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.ExerciseTemplateFilter
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.ui.common.NavArgs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TemplateEditorViewModelTest {
    private val templates = FakeTemplateRepository()
    private val auth = FakeAuthRepository()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun savesPreparationSettingsOfANewTemplate() {
        val viewModel = TemplateEditorViewModel(SavedStateHandle(), templates, auth)

        viewModel.onAction(TemplateEditorAction.NameChanged("Martwy ciąg"))
        viewModel.onAction(TemplateEditorAction.PrepCountdownChanged(10))
        viewModel.onAction(TemplateEditorAction.PreparationSoundsToggled(false))
        viewModel.onAction(TemplateEditorAction.Save)

        val settings = templates.saved.single().trainingPlan().settings
        assertEquals(10, settings.prepCountdownSeconds)
        assertFalse(settings.preparationSounds)
    }

    @Test
    fun keepsPreparationSettingsAndRequiredDevicesWhenEditing() {
        val device = Device("d1", "Moduł", "1.0.0")
        templates.stored = ExerciseTemplate(
            id = "template",
            userId = "user",
            name = "Martwy ciąg",
            sequenceJson = listOf(
                TrackingSettingsStep(prepCountdownSeconds = 5, preparationSounds = false),
                SetStep(reps = 5, weightKg = 100.0),
            ),
            requiredDevices = listOf(device),
            createdAt = Instant.fromEpochMilliseconds(0),
        )
        val viewModel = TemplateEditorViewModel(SavedStateHandle(mapOf(NavArgs.TEMPLATE_ID to "template")), templates, auth)
        assertEquals(5, viewModel.uiState.value.prepCountdownSeconds)
        assertFalse(viewModel.uiState.value.preparationSounds)

        viewModel.onAction(TemplateEditorAction.RepsChanged(viewModel.uiState.value.sets.single().key, "3"))
        viewModel.onAction(TemplateEditorAction.Save)

        val saved = templates.saved.single()
        assertEquals("template", saved.id)
        assertEquals(listOf(device), saved.requiredDevices)
        assertEquals(5, saved.trainingPlan().settings.prepCountdownSeconds)
        assertEquals(listOf(SetStep(reps = 3, weightKg = 100.0)), saved.trainingPlan().sets)
    }

    @Test
    fun limitsTheCountdownAndCountsRequiredModules() {
        val viewModel = TemplateEditorViewModel(SavedStateHandle(), templates, auth)

        viewModel.onAction(TemplateEditorAction.PrepCountdownChanged(60))
        assertEquals(TrackingSettingsStep.PREP_COUNTDOWN_SECONDS_RANGE.last, viewModel.uiState.value.prepCountdownSeconds)

        assertEquals(1, viewModel.uiState.value.requiredModules)
        viewModel.onAction(TemplateEditorAction.SymmetryTrackingToggled(true))
        assertEquals(2, viewModel.uiState.value.requiredModules)
    }

    private class FakeTemplateRepository : IExerciseTemplateRepository {
        var stored: ExerciseTemplate? = null
        val saved = mutableListOf<ExerciseTemplate>()

        override suspend fun upsert(entity: ExerciseTemplate) {
            saved += entity
        }

        override suspend fun getById(id: String): ExerciseTemplate? = stored?.takeIf { it.id == id }

        override suspend fun get(ids: List<String>): List<ExerciseTemplate> = TODO()

        override suspend fun getAvailable(): List<ExerciseTemplate> = TODO()

        override suspend fun search(filter: ExerciseTemplateFilter, pageRequest: PageRequest): Page<ExerciseTemplate> = TODO()

        override fun observeById(id: String): Flow<ExerciseTemplate?> = TODO()

        override fun observeAvailable(): Flow<List<ExerciseTemplate>> = TODO()

        override fun observeSearch(filter: ExerciseTemplateFilter, pageRequest: PageRequest): Flow<Page<ExerciseTemplate>> = TODO()

        override suspend fun deleteById(id: String) = TODO()
    }

    private class FakeAuthRepository : IAuthRepository {
        override val state: StateFlow<AuthState> = MutableStateFlow(AuthState.Initializing)
        override val user: StateFlow<AuthUser?> = MutableStateFlow(AuthUser("user"))

        override suspend fun signIn(email: String, password: String) = TODO()

        override suspend fun signUp(email: String, password: String): SignUpOutcome = TODO()

        override suspend fun signOut() = TODO()

        override suspend fun sendPasswordReset(email: String) = TODO()
    }
}
