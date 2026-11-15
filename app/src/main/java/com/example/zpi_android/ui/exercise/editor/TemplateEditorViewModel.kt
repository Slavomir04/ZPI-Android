package com.example.zpi_android.ui.exercise.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.exercise.AdvancedTrackingSettings
import com.example.zpi_android.ui.exercise.session.SetPreparation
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
 *
 * @property key stały identyfikator wiersza
 * @property reps liczba powtórzeń w postaci tekstu z pola
 * @property weight ciężar (kg) w postaci tekstu z pola
 * @property repsError czy pole powtórzeń ma błąd walidacji
 * @property weightError czy pole ciężaru ma błąd walidacji
 */
data class SetDraft(
    val key: Long,
    val reps: String = "",
    val weight: String = "",
    val repsError: Boolean = false,
    val weightError: Boolean = false,
)

/** Stan formularza edytora szablonu. */
data class TemplateEditorUiState(
    /** Tryb edytora. */
    val mode: EditorMode = EditorMode.NEW,
    /** Czy szablon jest jeszcze wczytywany. */
    val isLoading: Boolean = false,
    /** Czy szablonu nie znaleziono (edycja albo kopia). */
    val notFound: Boolean = false,
    /** Czy użytkownik jest zalogowany – zapis wymaga zalogowania. */
    val isSignedIn: Boolean = true,
    /** Nazwa szablonu. */
    val name: String = "",
    /** Opis szablonu. */
    val description: String = "",
    /** Wiersze serii w formularzu. */
    val sets: List<SetDraft> = emptyList(),
    /** Czy mierzyć dynamikę ruchu. */
    val movementDynamics: Boolean = true,
    /** Czy liczyć powtórzenia. */
    val repCounting: Boolean = true,
    /** Czy wykrywać pauzy. */
    val pauseTracking: Boolean = false,
    /** Próg pauzy w sekundach, w postaci tekstu z pola. */
    val pauseThresholdSeconds: String = (TrackingSettingsStep.DEFAULT_PAUSE_THRESHOLD_MILLIS / 1000).toString(),
    /** Czy po przekroczeniu progu pauzy odtworzyć sygnał dźwiękowy. */
    val pauseSoundAlert: Boolean = true,
    /** Pomiar symetrii (wymaga dwóch aktywnych modułów GIMU w trakcie ćwiczenia). */
    val symmetryTracking: Boolean = false,
    /** Ustawienia zaawansowane (progi bezruchu, powtórzeń, prędkości) – zmieniane na ekranie „Testuj ustawienia”. */
    val advanced: AdvancedTrackingSettings = AdvancedTrackingSettings(),
    /** Odliczanie przed serią (s), jedna z wartości [SetPreparation.COUNTDOWN_OPTIONS_SECONDS]. */
    val prepCountdownSeconds: Int = 0,
    /** Sygnały dźwiękowe odliczania i kalibracji. */
    val preparationSounds: Boolean = true,
    /** Aktywne moduły pomiarowe z bazy (IDeviceRepository) – do przypisania do szablonu. */
    val availableDevices: List<Device> = emptyList(),
    /** Identyfikatory modułów przypisanych do szablonu. */
    val selectedDeviceIds: Set<String> = emptySet(),
    /** Liczba kroków Movement/Stop w sekwencji – edytor ich nie zmienia, ale zachowuje. */
    val preservedStepCount: Int = 0,
    /** Błąd walidacji nazwy albo `null`. */
    val nameError: String? = null,
    /** Błąd walidacji progu pauzy albo `null`. */
    val pauseThresholdError: String? = null,
    /** Błąd, gdy nie wybrano żadnego mierzonego parametru, albo `null`. */
    val measurementError: String? = null,
    /** Błąd zapisu w repozytorium albo `null`. */
    val saveError: String? = null,
    /** Czy trwa zapis. */
    val isSaving: Boolean = false,
    /** Czy szablon zapisano – ekran wtedy się zamyka. */
    val isSaved: Boolean = false,
) {
    /** Czy można dodać serię (limit [MAX_SETS]). */
    val canAddSet: Boolean get() = sets.size < MAX_SETS
    /** Czy można usunąć serię – szablon ma co najmniej jedną. */
    val canRemoveSet: Boolean get() = sets.size > 1
    /** Czy któryś wiersz serii ma błąd walidacji. */
    val hasSetErrors: Boolean get() = sets.any { it.repsError || it.weightError }

    /** Ograniczenia formularza. */
    companion object {
        /** Największa liczba serii w szablonie. */
        const val MAX_SETS = 20
    }
}

/**
 * Wszystkie zdarzenia z ekranu edytora. Zamiast kilkunastu osobnych lambd ekran dostaje jedną:
 * `onAction: (TemplateEditorAction) -> Unit`. `sealed` = kompilator zna pełną listę
 * przypadków, więc `when` w ViewModelu musi obsłużyć każdy z nich.
 */
sealed interface TemplateEditorAction {
    /**
     * Zmiana nazwy.
     * @property value nowa nazwa
     */
    data class NameChanged(val value: String) : TemplateEditorAction
    /**
     * Zmiana opisu.
     * @property value nowy opis
     */
    data class DescriptionChanged(val value: String) : TemplateEditorAction
    /**
     * Zmiana liczby powtórzeń w serii.
     * @property setKey stały identyfikator wiersza serii ([SetDraft.key])
     * @property value tekst z pola
     */
    data class RepsChanged(val setKey: Long, val value: String) : TemplateEditorAction
    /**
     * Zmiana ciężaru w serii.
     * @property setKey stały identyfikator wiersza serii ([SetDraft.key])
     * @property value tekst z pola (kg)
     */
    data class WeightChanged(val setKey: Long, val value: String) : TemplateEditorAction
    /** Dodanie serii z wartościami skopiowanymi z ostatniej. */
    data object AddSet : TemplateEditorAction
    /**
     * Usunięcie serii.
     * @property setKey stały identyfikator wiersza serii ([SetDraft.key])
     */
    data class RemoveSet(val setKey: Long) : TemplateEditorAction
    /**
     * Włączenie albo wyłączenie pomiaru dynamiki.
     * @property enabled nowy stan
     */
    data class MovementDynamicsToggled(val enabled: Boolean) : TemplateEditorAction
    /**
     * Włączenie albo wyłączenie liczenia powtórzeń.
     * @property enabled nowy stan
     */
    data class RepCountingToggled(val enabled: Boolean) : TemplateEditorAction
    /**
     * Włączenie albo wyłączenie wykrywania pauz.
     * @property enabled nowy stan
     */
    data class PauseTrackingToggled(val enabled: Boolean) : TemplateEditorAction
    /**
     * Zmiana progu pauzy.
     * @property value tekst z pola (s)
     */
    data class PauseThresholdChanged(val value: String) : TemplateEditorAction
    /**
     * Włączenie albo wyłączenie sygnału dźwiękowego pauzy.
     * @property enabled nowy stan
     */
    data class PauseSoundToggled(val enabled: Boolean) : TemplateEditorAction
    /**
     * Włączenie albo wyłączenie pomiaru symetrii.
     * @property enabled nowy stan
     */
    data class SymmetryTrackingToggled(val enabled: Boolean) : TemplateEditorAction
    /**
     * Zaznaczenie albo odznaczenie modułu.
     * @property deviceId identyfikator modułu
     * @property selected `true` = moduł przypisany do szablonu
     */
    data class DeviceToggled(val deviceId: String, val selected: Boolean) : TemplateEditorAction
    /**
     * Ustawienia zaawansowane wrócone z ekranu „Testuj ustawienia”.
     * @property settings nowe ustawienia
     */
    data class AdvancedSettingsChanged(val settings: AdvancedTrackingSettings) : TemplateEditorAction
    /** Przywrócenie domyślnych ustawień zaawansowanych. */
    data object ResetAdvancedSettings : TemplateEditorAction
    /**
     * Wybór czasu odliczania przed serią.
     * @property seconds jedna z wartości [SetPreparation.COUNTDOWN_OPTIONS_SECONDS]
     */
    data class PrepCountdownChanged(val seconds: Int) : TemplateEditorAction
    /**
     * Włączenie / wyłączenie sygnałów odliczania i kalibracji.
     * @property enabled nowy stan
     */
    data class PreparationSoundsToggled(val enabled: Boolean) : TemplateEditorAction
    /** Zamknięcie komunikatu o błędzie zapisu. */
    data object DismissSaveError : TemplateEditorAction
    /** Walidacja i zapis szablonu. */
    data object Save : TemplateEditorAction
}

/** Wczytuje szablon według argumentów trasy, waliduje formularz i zapisuje szablon w repozytorium. */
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
    /** Stan formularza. */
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
                symmetryTracking = plan.settings.symmetryTracking,
                advanced = plan.settings.effectiveAdvanced,
                prepCountdownSeconds = plan.settings.prepCountdownSeconds.coerceToCountdownOption(),
                preparationSounds = plan.settings.preparationSounds,
                selectedDeviceIds = template.requiredDevices.map { it.id }.toSet(),
                preservedStepCount = plan.otherSteps.size,
            )
        }
    }

    /** Obsługuje zdarzenie [action] z ekranu edytora. */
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

            is TemplateEditorAction.SymmetryTrackingToggled ->
                _uiState.update { it.copy(symmetryTracking = action.enabled, measurementError = null) }

            is TemplateEditorAction.DeviceToggled -> _uiState.update { state ->
                state.copy(
                    selectedDeviceIds = if (action.selected) state.selectedDeviceIds + action.deviceId else state.selectedDeviceIds - action.deviceId,
                )
            }

            is TemplateEditorAction.AdvancedSettingsChanged ->
                _uiState.update { it.copy(advanced = action.settings.coerced()) }

            TemplateEditorAction.ResetAdvancedSettings ->
                _uiState.update { it.copy(advanced = AdvancedTrackingSettings()) }

            is TemplateEditorAction.PrepCountdownChanged ->
                _uiState.update { it.copy(prepCountdownSeconds = action.seconds.coerceToCountdownOption()) }

            is TemplateEditorAction.PreparationSoundsToggled ->
                _uiState.update { it.copy(preparationSounds = action.enabled) }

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
        val measurementError = if (!state.movementDynamics && !state.repCounting && !state.pauseTracking && !state.symmetryTracking) {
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
                symmetryTracking = state.symmetryTracking,
                // Domyślnych nie zapisujemy – szablon zostaje taki jak dotąd, a przyszła zmiana domyślnych go obejmie.
                advanced = state.advanced.takeUnless { it.isDefault },
                prepCountdownSeconds = state.prepCountdownSeconds,
                preparationSounds = state.preparationSounds,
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

/** Najbliższa dostępna wartość odliczania (np. z ręcznie zmienionego JSON-a). */
internal fun Int.coerceToCountdownOption(): Int =
    SetPreparation.COUNTDOWN_OPTIONS_SECONDS.minBy { kotlin.math.abs(it - this) }
