package com.example.zpi_android.ui.exercise.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.device.IDeviceRepository
import com.example.zpi_android.domain.exercise.ExerciseStep
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.ui.common.NavArgs
import com.example.zpi_android.ui.exercise.formatWeight
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Tryb edytora – zależy od argumentów trasy i od tego, czyj jest szablon. */
enum class EditorMode {
    NEW,  // nowy szablon
    EDIT, // edycja własnego szablonu (to samo id)
    COPY, // kopia szablonu udostępnionego/cudzego – zapisywana jako nowy, własny szablon
}

/**
 * Wiersz serii w formularzu. Liczby trzymamy jako String, bo użytkownik w trakcie pisania
 * wpisuje stany pośrednie („62,” albo puste pole) – parsujemy dopiero przy zapisie.
 * `key` to stały identyfikator wiersza (potrzebny, gdy usuwamy serię ze środka listy).
 */
data class SetDraft(
    val key: Long,
    val reps: String = "",
    val weight: String = "",
    val repsError: Boolean = false,
    val weightError: Boolean = false,
)

data class TemplateEditorUiState(
    val mode: EditorMode = EditorMode.NEW,
    val isLoading: Boolean = false,
    val notFound: Boolean = false,
    val isSignedIn: Boolean = true,
    val name: String = "",
    val description: String = "",
    val sets: List<SetDraft> = emptyList(),
    val movementDynamics: Boolean = true,
    val repCounting: Boolean = true,
    val pauseTracking: Boolean = false,
    val pauseThresholdSeconds: String = (TrackingSettingsStep.DEFAULT_PAUSE_THRESHOLD_MILLIS / 1000).toString(),
    val pauseSoundAlert: Boolean = true,
    /** Aktywne moduły pomiarowe z bazy (IDeviceRepository) – do przypisania do szablonu. */
    val availableDevices: List<Device> = emptyList(),
    val selectedDeviceIds: Set<String> = emptySet(),
    /** Liczba kroków Movement/Stop w sekwencji – edytor ich nie zmienia, ale zachowuje. */
    val preservedStepCount: Int = 0,
    val nameError: String? = null,
    val pauseThresholdError: String? = null,
    val measurementError: String? = null,
    val saveError: String? = null,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
) {
    val canAddSet: Boolean get() = sets.size < MAX_SETS
    val canRemoveSet: Boolean get() = sets.size > 1
    val hasSetErrors: Boolean get() = sets.any { it.repsError || it.weightError }

    companion object {
        const val MAX_SETS = 20
    }
}

/**
 * Wszystkie zdarzenia z ekranu edytora. Zamiast kilkunastu osobnych lambd ekran dostaje jedną:
 * `onAction: (TemplateEditorAction) -> Unit`. `sealed` = kompilator zna pełną listę
 * przypadków, więc `when` w ViewModelu musi obsłużyć każdy z nich.
 */
sealed interface TemplateEditorAction {
    data class NameChanged(val value: String) : TemplateEditorAction
    data class DescriptionChanged(val value: String) : TemplateEditorAction
    data class RepsChanged(val setKey: Long, val value: String) : TemplateEditorAction
    data class WeightChanged(val setKey: Long, val value: String) : TemplateEditorAction
    data object AddSet : TemplateEditorAction
    data class RemoveSet(val setKey: Long) : TemplateEditorAction
    data class MovementDynamicsToggled(val enabled: Boolean) : TemplateEditorAction
    data class RepCountingToggled(val enabled: Boolean) : TemplateEditorAction
    data class PauseTrackingToggled(val enabled: Boolean) : TemplateEditorAction
    data class PauseThresholdChanged(val value: String) : TemplateEditorAction
    data class PauseSoundToggled(val enabled: Boolean) : TemplateEditorAction
    data class DeviceToggled(val deviceId: String, val selected: Boolean) : TemplateEditorAction
    data object DismissSaveError : TemplateEditorAction
    data object Save : TemplateEditorAction
}

@OptIn(ExperimentalTime::class)
@HiltViewModel
class TemplateEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val templateRepository: IExerciseTemplateRepository,
    private val deviceRepository: IDeviceRepository,
    private val authRepository: IAuthRepository,
) : ViewModel() {

    private val templateId: String? = savedStateHandle[NavArgs.TEMPLATE_ID]
    private val copyRequested: Boolean = savedStateHandle[NavArgs.COPY] ?: false

    /** Wczytany szablon (edycja/kopia) – potrzebny do zachowania createdAt i kroków Movement/Stop. */
    private var loadedTemplate: ExerciseTemplate? = null
    private var preservedSteps: List<ExerciseStep> = emptyList()

    private var nextSetKey = 0L

    private val _uiState = MutableStateFlow(
        TemplateEditorUiState(
            mode = if (templateId == null) EditorMode.NEW else if (copyRequested) EditorMode.COPY else EditorMode.EDIT,
            isLoading = templateId != null,
            isSignedIn = authRepository.user.value != null,
            sets = listOf(SetDraft(key = newSetKey())),
        ),
    )
    val uiState: StateFlow<TemplateEditorUiState> = _uiState.asStateFlow()

    init {
        val id = templateId
        if (id != null) viewModelScope.launch { load(id) }

        // Lista modułów z bazy – aktualizuje się sama, gdy synchronizacja dociągnie nowe urządzenia.
        viewModelScope.launch {
            deviceRepository.observeAll()
                .catch { emit(emptyList()) }
                .collect { devices -> _uiState.update { it.copy(availableDevices = devices) } }
        }
        viewModelScope.launch {
            authRepository.user.collect { user -> _uiState.update { it.copy(isSignedIn = user != null) } }
        }
    }

    private suspend fun load(id: String) {
        val template = try {
            templateRepository.getById(id)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            null
        }
        if (template == null) {
            _uiState.update { it.copy(isLoading = false, notFound = true) }
            return
        }
        loadedTemplate = template
        val plan = template.trainingPlan()
        preservedSteps = plan.otherSteps

        // Cudzego/udostępnionego szablonu nie da się nadpisać (repozytorium sprawdza właściciela) – edytujemy kopię.
        val isOwned = template.userId != null && template.userId == authRepository.user.value?.id
        val mode = if (copyRequested || !isOwned) EditorMode.COPY else EditorMode.EDIT

        _uiState.update { state ->
            state.copy(
                mode = mode,
                isLoading = false,
                name = if (mode == EditorMode.COPY) "${template.name} (kopia)".take(MAX_NAME_LENGTH) else template.name,
                description = template.description.orEmpty(),
                sets = plan.sets.map { set ->
                    SetDraft(
                        key = newSetKey(),
                        reps = set.reps?.toString().orEmpty(),
                        weight = set.weightKg?.let(::formatWeight).orEmpty(),
                    )
                },
                movementDynamics = plan.settings.movementDynamics,
                repCounting = plan.settings.repCounting,
                pauseTracking = plan.settings.pauseTracking,
                pauseThresholdSeconds = (plan.settings.pauseThresholdMillis / 1000.0).roundToInt().toString(),
                pauseSoundAlert = plan.settings.pauseSoundAlert,
                selectedDeviceIds = template.requiredDevices.map { it.id }.toSet(),
                preservedStepCount = plan.otherSteps.size,
            )
        }
    }

    fun onAction(action: TemplateEditorAction) {
        when (action) {
            is TemplateEditorAction.NameChanged ->
                _uiState.update { it.copy(name = action.value.take(MAX_NAME_LENGTH), nameError = null) }

            is TemplateEditorAction.DescriptionChanged ->
                _uiState.update { it.copy(description = action.value.take(MAX_DESCRIPTION_LENGTH)) }

            is TemplateEditorAction.RepsChanged -> updateSet(action.setKey) {
                it.copy(reps = action.value.filter(Char::isDigit).take(3), repsError = false)
            }

            is TemplateEditorAction.WeightChanged -> updateSet(action.setKey) {
                it.copy(weight = sanitizeDecimal(action.value), weightError = false)
            }

            TemplateEditorAction.AddSet -> _uiState.update { state ->
                if (!state.canAddSet) return@update state
                // Nowa seria kopiuje wartości z ostatniej – zwykle kolejne serie są podobne.
                val last = state.sets.lastOrNull()
                val newSet = SetDraft(key = newSetKey(), reps = last?.reps.orEmpty(), weight = last?.weight.orEmpty())
                state.copy(sets = state.sets + newSet)
            }

            is TemplateEditorAction.RemoveSet -> _uiState.update { state ->
                if (!state.canRemoveSet) state else state.copy(sets = state.sets.filterNot { it.key == action.setKey })
            }

            is TemplateEditorAction.MovementDynamicsToggled ->
                _uiState.update { it.copy(movementDynamics = action.enabled, measurementError = null) }

            is TemplateEditorAction.RepCountingToggled ->
                _uiState.update { it.copy(repCounting = action.enabled, measurementError = null) }

            is TemplateEditorAction.PauseTrackingToggled ->
                _uiState.update { it.copy(pauseTracking = action.enabled, measurementError = null) }

            is TemplateEditorAction.PauseThresholdChanged ->
                _uiState.update { it.copy(pauseThresholdSeconds = action.value.filter(Char::isDigit).take(3), pauseThresholdError = null) }

            is TemplateEditorAction.PauseSoundToggled ->
                _uiState.update { it.copy(pauseSoundAlert = action.enabled) }

            is TemplateEditorAction.DeviceToggled -> _uiState.update { state ->
                state.copy(
                    selectedDeviceIds = if (action.selected) state.selectedDeviceIds + action.deviceId else state.selectedDeviceIds - action.deviceId,
                )
            }

            TemplateEditorAction.DismissSaveError -> _uiState.update { it.copy(saveError = null) }

            TemplateEditorAction.Save -> save()
        }
    }

    private fun save() {
        val state = _uiState.value
        if (state.isSaving || state.isLoading || state.notFound) return

        // 1. Walidacja – zbieramy wszystkie błędy naraz, żeby użytkownik widział je jednocześnie.
        val nameError = if (state.name.isBlank()) "Podaj nazwę ćwiczenia" else null
        val checkedSets = state.sets.map { set ->
            set.copy(repsError = !isValidReps(set.reps), weightError = !isValidWeight(set.weight))
        }
        val range = TrackingSettingsStep.PAUSE_THRESHOLD_SECONDS_RANGE
        val thresholdSeconds = state.pauseThresholdSeconds.toIntOrNull()
        val thresholdError = if (state.pauseTracking && (thresholdSeconds == null || thresholdSeconds !in range)) {
            "Podaj czas od ${range.first} do ${range.last} s"
        } else {
            null
        }
        val measurementError = if (!state.movementDynamics && !state.repCounting && !state.pauseTracking) {
            "Wybierz co najmniej jeden mierzony parametr."
        } else {
            null
        }
        val hasErrors = nameError != null || thresholdError != null || measurementError != null ||
            checkedSets.any { it.repsError || it.weightError }
        if (hasErrors) {
            _uiState.update {
                it.copy(nameError = nameError, sets = checkedSets, pauseThresholdError = thresholdError, measurementError = measurementError)
            }
            return
        }

        // Repozytorium zapisuje tylko szablony zalogowanego właściciela.
        val userId = authRepository.user.value?.id
        if (userId == null) {
            _uiState.update { it.copy(saveError = "Zaloguj się, aby zapisać szablon.") }
            return
        }

        // 2. Zamiana stanu formularza (Stringi) na model domenowy.
        val plan = TrainingPlan(
            sets = state.sets.map { SetStep(reps = it.reps.toIntOrNull(), weightKg = parseWeight(it.weight)) },
            settings = TrackingSettingsStep(
                movementDynamics = state.movementDynamics,
                repCounting = state.repCounting,
                pauseTracking = state.pauseTracking,
                pauseThresholdMillis = (thresholdSeconds?.takeIf { it in range }
                    ?: (TrackingSettingsStep.DEFAULT_PAUSE_THRESHOLD_MILLIS / 1000)) * 1000,
                pauseSoundAlert = state.pauseSoundAlert,
            ),
            otherSteps = preservedSteps,
        )
        val now = Clock.System.now()
        val existing = loadedTemplate
        // Lista z bazy mogła jeszcze nie dojść – wtedy korzystamy z urządzeń zapisanych w szablonie.
        val knownDevices = (state.availableDevices + existing?.requiredDevices.orEmpty()).distinctBy { it.id }
        val devices = knownDevices.filter { it.id in state.selectedDeviceIds }
        val template = if (state.mode == EditorMode.EDIT && existing != null) {
            existing.copy(
                name = state.name.trim(),
                description = state.description.trim().ifBlank { null },
                sequenceJson = plan.toSequence(),
                requiredDevices = devices,
                updatedAt = now,
            )
        } else {
            ExerciseTemplate(
                id = UUID.randomUUID().toString(),
                userId = userId,
                name = state.name.trim(),
                description = state.description.trim().ifBlank { null },
                minAppVersion = existing?.minAppVersion,
                sequenceJson = plan.toSequence(),
                requiredDevices = devices,
                createdAt = now,
            )
        }

        // 3. Zapis w korutynie. Po sukcesie flaga isSaved – ekran reaguje na nią i wraca do listy.
        _uiState.update { it.copy(isSaving = true, saveError = null) }
        viewModelScope.launch {
            try {
                templateRepository.upsert(template)
                _uiState.update { it.copy(isSaving = false, isSaved = true) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update { it.copy(isSaving = false, saveError = "Nie udało się zapisać szablonu (${error.message})") }
            }
        }
    }

    private fun updateSet(key: Long, transform: (SetDraft) -> SetDraft) {
        _uiState.update { state ->
            state.copy(sets = state.sets.map { if (it.key == key) transform(it) else it })
        }
    }

    private fun newSetKey(): Long = nextSetKey++

    private companion object {
        const val MAX_NAME_LENGTH = 60
        const val MAX_DESCRIPTION_LENGTH = 200
        const val MAX_REPS = 999
        const val MAX_WEIGHT_KG = 999.0

        fun isValidReps(text: String): Boolean =
            text.isBlank() || text.toIntOrNull()?.let { it in 1..MAX_REPS } == true

        fun isValidWeight(text: String): Boolean =
            text.isBlank() || parseWeight(text)?.let { it in 0.0..MAX_WEIGHT_KG } == true

        /** Akceptuje zarówno „62.5”, jak i „62,5” (polska klawiatura). */
        fun parseWeight(text: String): Double? = text.replace(',', '.').toDoubleOrNull()

        /** Zostawia tylko cyfry i jeden separator dziesiętny, maks. 6 znaków. */
        fun sanitizeDecimal(input: String): String {
            val result = StringBuilder()
            var hasSeparator = false
            for (char in input) {
                when {
                    char.isDigit() -> result.append(char)
                    (char == '.' || char == ',') && !hasSeparator -> {
                        hasSeparator = true
                        result.append(char)
                    }
                }
            }
            return result.toString().take(6)
        }
    }
}
