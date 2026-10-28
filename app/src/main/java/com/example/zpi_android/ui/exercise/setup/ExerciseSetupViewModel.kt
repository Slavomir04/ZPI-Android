package com.example.zpi_android.ui.exercise.setup

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.data.ble.IDeviceButtonEvents
import com.example.zpi_android.data.simulation.SimulatedGimuHub
import com.example.zpi_android.data.simulation.isSimulatedDeviceId
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.ui.common.NavArgs
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Etapy przygotowania ćwiczenia z pomiarem symetrii. */
enum class SetupStep {
    LOADING,
    NOT_FOUND,
    /** Za mało aktywnych modułów – komunikat i przejście do ekranu urządzeń. */
    NEEDS_DEVICES,
    /** Dwa moduły aktywne – instrukcja montażu i wskazanie prawego modułu. */
    MOUNTING,
}

/** Aktywny moduł na ekranie przygotowania. */
data class SetupDeviceUi(
    /** Identyfikator modułu. */
    val id: String,
    /** Nazwa modułu. */
    val name: String,
    /** Krótki identyfikator do odróżnienia modułów o tej samej nazwie. */
    val shortId: String,
    /** Czy moduł pochodzi z symulatora. */
    val isSimulated: Boolean,
    /** Czy moduł potrafi zgłosić naciśnięcie przycisku (tylko symulowane – patrz [IDeviceButtonEvents]). */
    val supportsButton: Boolean,
    /** Przypisana strona; `null`, gdy prawy moduł nie został jeszcze wskazany. */
    val side: BodySide? = null,
)

/**
 * Polecenie dla ekranu: przejdź do treningu. `assignment == null` → ćwiczenie bez symetrii.
 *
 * @property templateId identyfikator szablonu
 * @property assignment przypisanie stron
 */
data class StartRequest(val templateId: String, val assignment: SideAssignment?)

/** Stan ekranu przygotowania ćwiczenia. */
data class ExerciseSetupUiState(
    /** Bieżący krok przygotowania. */
    val step: SetupStep = SetupStep.LOADING,
    /** Nazwa szablonu. */
    val templateName: String = "",
    /** Liczba modułów wymagana do pomiaru symetrii. */
    val requiredDevices: Int = TrackingSettingsStep.SYMMETRY_DEVICE_COUNT,
    /** Aktywne (połączone) moduły w stałej kolejności. */
    val activeDevices: List<SetupDeviceUi> = emptyList(),
    /** Przypisanie stron; `null` do czasu wskazania prawego modułu. */
    val assignment: SideAssignment? = null,
    /** Panel testowy z „naciśnięciem przycisku” – tylko gdy symulacja włączona i jest połączony moduł symulowany. */
    val canSimulateButton: Boolean = false,
    /** Ustawiane po „Rozpocznij” – ekran nawiguje i zgłasza [ExerciseSetupAction.StartHandled]. */
    val startRequest: StartRequest? = null,
) {
    /** Czy można rozpocząć ćwiczenie – montaż pokazany i strony przypisane. */
    val canStart: Boolean get() = step == SetupStep.MOUNTING && assignment != null
    /** Żaden z modułów nie zgłasza przycisku → ekran od razu podpowiada wskazanie ręczne. */
    val buttonUnavailable: Boolean get() = activeDevices.none { it.supportsButton }
}

/** Zdarzenia z ekranu przygotowania. */
sealed interface ExerciseSetupAction {
    /**
     * Ręczne wskazanie prawego modułu (gdy moduł nie zgłasza naciśnięcia przycisku).
     *
     * @property deviceId identyfikator modułu, który staje się prawym
     */
    data class AssignRight(val deviceId: String) : ExerciseSetupAction
    /** Zamiana stron modułów. */
    data object SwapSides : ExerciseSetupAction
    /**
     * Tryb testowy: „naciśnij przycisk” na symulowanym module.
     *
     * @property deviceId identyfikator symulowanego modułu
     */
    data class SimulateButtonPress(val deviceId: String) : ExerciseSetupAction
    /** Rozpoczęcie ćwiczenia z bieżącym przypisaniem. */
    data object Start : ExerciseSetupAction
    /** Potwierdzenie, że ekran przeszedł do treningu. */
    data object StartHandled : ExerciseSetupAction
}

/**
 * Przygotowanie ćwiczenia z pomiarem symetrii:
 * 1. sprawdza, czy są dwa aktywne moduły (na bieżąco – po powrocie z ekranu urządzeń stan sam się odświeża),
 * 2. pokazuje instrukcję montażu,
 * 3. ustala, który moduł jest prawy: naciśnięcie przycisku na module albo wskazanie ręczne; drugi to lewy,
 * 4. przekazuje przypisanie do treningu.
 * Gdy któryś moduł się rozłączy, wraca do kroku 1, a przypisanie jest kasowane (mogło dotyczyć innego modułu).
 */
@HiltViewModel
class ExerciseSetupViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val templateRepository: IExerciseTemplateRepository,
    private val sensors: IBleSensorManager,
    private val buttons: IDeviceButtonEvents,
    private val simulator: SimulatedGimuHub,
) : ViewModel() {

    private val templateId: String = requireNotNull(savedStateHandle[NavArgs.TEMPLATE_ID]) { "Brak id szablonu" }

    private val _uiState = MutableStateFlow(ExerciseSetupUiState())
    /** Stan ekranu przygotowania. */
    val uiState: StateFlow<ExerciseSetupUiState> = _uiState.asStateFlow()

    private var template: ExerciseTemplate? = null
    private var connectedIds: List<String> = emptyList()
    private val names = HashMap<String, String>()

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch {
            sensors.availableDevicesFlow.collect { devices ->
                devices.values.forEach { info -> info.name?.takeIf { it.isNotBlank() }?.let { names[info.id] = it } }
                publish()
            }
        }
        viewModelScope.launch {
            sensors.connectionStatesFlow.collect { states ->
                // Kolejność stała (po id), żeby karty modułów nie zamieniały się miejscami.
                connectedIds = states.filterValues { it == DeviceConnectionState.DEVICE_STATE_CONNECTED }.keys.sorted()
                publish()
            }
        }
        viewModelScope.launch {
            buttons.buttonPresses.collect { press -> onButtonPress(press.deviceId) }
        }
    }

    private suspend fun load() {
        val loaded = try {
            templateRepository.getById(templateId)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            null
        }
        template = loaded
        if (loaded == null) {
            _uiState.update { it.copy(step = SetupStep.NOT_FOUND) }
            return
        }
        val settings = loaded.trainingPlan().settings
        if (!settings.symmetryTracking) {
            // Bez symetrii przygotowanie nie jest potrzebne – od razu do treningu.
            _uiState.update { it.copy(templateName = loaded.name, startRequest = StartRequest(templateId, assignment = null)) }
            return
        }
        _uiState.update { it.copy(templateName = loaded.name, requiredDevices = settings.requiredActiveDevices) }
        publish()
    }

    /** Obsługuje zdarzenie [action] z ekranu przygotowania. */
    fun onAction(action: ExerciseSetupAction) {
        when (action) {
            is ExerciseSetupAction.AssignRight -> assignRight(action.deviceId, SideAssignment.Method.MANUAL)
            ExerciseSetupAction.SwapSides -> _uiState.value.assignment?.let { current ->
                _uiState.update { it.copy(assignment = current.swapped()) }
                publish()
            }
            is ExerciseSetupAction.SimulateButtonPress -> simulator.simulateButtonPress(action.deviceId)
            ExerciseSetupAction.Start -> {
                val state = _uiState.value
                val assignment = state.assignment
                if (state.canStart && assignment != null) _uiState.update { it.copy(startRequest = StartRequest(templateId, assignment)) }
            }
            ExerciseSetupAction.StartHandled -> _uiState.update { it.copy(startRequest = null) }
        }
    }

    private fun onButtonPress(deviceId: String) {
        if (_uiState.value.step != SetupStep.MOUNTING) return
        val method = if (isSimulatedDeviceId(deviceId)) SideAssignment.Method.SIMULATED_BUTTON else SideAssignment.Method.DEVICE_BUTTON
        assignRight(deviceId, method)
    }

    private fun assignRight(rightId: String, method: SideAssignment.Method) {
        val pair = activePair() ?: return
        if (rightId !in pair) return
        val leftId = pair.first { it != rightId }
        _uiState.update { it.copy(assignment = SideAssignment(leftDeviceId = leftId, rightDeviceId = rightId, method = method)) }
        publish()
    }

    /** Dwa moduły biorące udział w pomiarze (limit połączeń to 2, więc zwykle po prostu wszystkie aktywne). */
    private fun activePair(): List<String>? = connectedIds.take(TrackingSettingsStep.SYMMETRY_DEVICE_COUNT)
        .takeIf { it.size == TrackingSettingsStep.SYMMETRY_DEVICE_COUNT }

    private fun publish() {
        val loaded = template ?: return
        if (!loaded.trainingPlan().settings.symmetryTracking) return
        val pair = activePair()
        _uiState.update { state ->
            // Przypisanie ważne tylko dla tej samej pary aktywnych modułów.
            val assignment = state.assignment?.takeIf { pair != null && it.leftDeviceId in pair && it.rightDeviceId in pair }
            val devices = connectedIds.map { id ->
                SetupDeviceUi(
                    id = id,
                    name = names[id] ?: simulator.devices.value.firstOrNull { it.id == id }?.name ?: DEFAULT_DEVICE_NAME,
                    shortId = if (isSimulatedDeviceId(id)) id else id.split(':').takeLast(2).joinToString(":", prefix = "…"),
                    isSimulated = isSimulatedDeviceId(id),
                    supportsButton = buttons.supportsButton(id),
                    side = assignment?.sideOf(id),
                )
            }
            state.copy(
                step = if (pair == null) SetupStep.NEEDS_DEVICES else SetupStep.MOUNTING,
                activeDevices = devices,
                assignment = assignment,
                canSimulateButton = simulator.isEnabled && devices.any { it.isSimulated },
            )
        }
    }

    private companion object {
        const val DEFAULT_DEVICE_NAME = "Moduł GIMU"
    }
}
