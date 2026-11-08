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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Etapy przygotowania ćwiczenia. */
enum class SetupStep {
    LOADING,
    NOT_FOUND,
    /** Za mało aktywnych modułów – komunikat i przejście do ekranu urządzeń. */
    NEEDS_DEVICES,
    /** Z symetrią: dwa moduły aktywne – instrukcja montażu i wskazanie prawego modułu. */
    MOUNTING,
    /** Bez symetrii: połączonych jest kilka modułów – użytkownik wybiera ten, który mierzy. */
    CHOOSE_DEVICE,
}

/** Sposób wyboru modułu pomiarowego w ćwiczeniu bez symetrii. */
enum class MeasuringSelectionMethod {
    /** Dotknięcie karty modułu w aplikacji. */
    TAP,
    /** Potrząśnięcie modułem (prawdziwy moduł) – patrz [ShakeDetector]. */
    SHAKE,
    /** Symulowane naciśnięcie przycisku (tryb testowy). */
    SIMULATED_BUTTON,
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
    /** Przypisana strona; `null`, gdy prawy moduł nie został jeszcze wskazany (albo ćwiczenie bez symetrii). */
    val side: BodySide? = null,
    /** Bez symetrii: czy to wybrany moduł pomiarowy. */
    val isMeasuring: Boolean = false,
)

/**
 * Polecenie dla ekranu: przejdź do treningu.
 *
 * @property templateId identyfikator szablonu
 * @property assignment przypisanie stron; `null` w ćwiczeniu bez symetrii
 * @property measuringDeviceId moduł pomiarowy w ćwiczeniu bez symetrii; `null` przy symetrii
 */
data class StartRequest(
    val templateId: String,
    val assignment: SideAssignment?,
    val measuringDeviceId: String? = null,
)

/** Stan ekranu przygotowania ćwiczenia. */
data class ExerciseSetupUiState(
    /** Bieżący krok przygotowania. */
    val step: SetupStep = SetupStep.LOADING,
    /** Nazwa szablonu. */
    val templateName: String = "",
    /** Czy ćwiczenie mierzy symetrię (dwa moduły) – inaczej jeden moduł pomiarowy. */
    val isSymmetry: Boolean = true,
    /** Liczba modułów wymagana przez ćwiczenie. */
    val requiredDevices: Int = TrackingSettingsStep.SYMMETRY_DEVICE_COUNT,
    /** Aktywne (połączone) moduły w stałej kolejności; bez symetrii – tylko te, które mogą mierzyć. */
    val activeDevices: List<SetupDeviceUi> = emptyList(),
    /** Przypisanie stron; `null` do czasu wskazania prawego modułu. */
    val assignment: SideAssignment? = null,
    /** Bez symetrii: wybrany moduł pomiarowy. */
    val measuringDeviceId: String? = null,
    /** Bez symetrii: jak wybrano moduł pomiarowy. */
    val measuringMethod: MeasuringSelectionMethod? = null,
    /** Panel testowy z „naciśnięciem przycisku” – tylko gdy symulacja włączona i jest połączony moduł symulowany. */
    val canSimulateButton: Boolean = false,
    /** Ustawiane po „Rozpocznij” – ekran nawiguje i zgłasza [ExerciseSetupAction.StartHandled]. */
    val startRequest: StartRequest? = null,
) {
    /** Czy można rozpocząć ćwiczenie. */
    val canStart: Boolean
        get() = when (step) {
            SetupStep.MOUNTING -> assignment != null
            SetupStep.CHOOSE_DEVICE -> activeDevices.any { it.isMeasuring }
            else -> false
        }
    /** Żaden z modułów nie zgłasza przycisku → ekran od razu podpowiada wskazanie ręczne. */
    val buttonUnavailable: Boolean get() = activeDevices.none { it.supportsButton }
    /** Czy wśród modułów jest prawdziwy – tylko on reaguje na potrząśnięcie (symulowany ma przycisk testowy). */
    val hasRealDevice: Boolean get() = activeDevices.any { !it.isSimulated }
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
     * Bez symetrii: wybór modułu pomiarowego dotknięciem.
     *
     * @property deviceId identyfikator modułu
     */
    data class SelectMeasuringDevice(val deviceId: String) : ExerciseSetupAction
    /**
     * Tryb testowy: „naciśnij przycisk” na symulowanym module.
     *
     * @property deviceId identyfikator symulowanego modułu
     */
    data class SimulateButtonPress(val deviceId: String) : ExerciseSetupAction
    /** Rozpoczęcie ćwiczenia z bieżącym przypisaniem / wyborem. */
    data object Start : ExerciseSetupAction
    /** Potwierdzenie, że ekran przeszedł do treningu. */
    data object StartHandled : ExerciseSetupAction
}

/**
 * Przygotowanie ćwiczenia – przez nie przechodzi każde ćwiczenie.
 *
 * **Z symetrią:**
 * 1. sprawdza, czy są dwa aktywne moduły (na bieżąco – po powrocie z ekranu urządzeń stan sam się odświeża),
 * 2. pokazuje instrukcję montażu,
 * 3. ustala, który moduł jest prawy: naciśnięcie przycisku na module albo wskazanie ręczne; drugi to lewy,
 * 4. przekazuje przypisanie do treningu.
 * Gdy któryś moduł się rozłączy, wraca do kroku 1, a przypisanie jest kasowane (mogło dotyczyć innego modułu).
 *
 * **Bez symetrii:** kandydaci to połączone moduły wymagane przez szablon (a gdy żaden nie jest połączony –
 * wszystkie połączone). Brak kandydatów → prośba o połączenie; jeden → od razu trening z tym modułem;
 * kilka → użytkownik wybiera moduł dotknięciem, potrząśnięciem (prawdziwy moduł) albo symulowanym przyciskiem.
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
    /** Czy polecenie startu już wydano – automatyczny start przy jednym module ma się zdarzyć tylko raz. */
    private var startIssued = false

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
        // Potrząśnięcie prawdziwym modułem wybiera go jako pomiarowy. Analiza ~200 próbek/s poza wątkiem głównym.
        viewModelScope.launch(Dispatchers.Default) {
            val detector = ShakeDetector()
            sensors.imuDataFlow.collect { sample ->
                if (isSimulatedDeviceId(sample.deviceId)) return@collect
                val shaken = detector.onSample(sample) ?: return@collect
                withContext(Dispatchers.Main) { onShake(shaken) }
            }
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
        _uiState.update {
            it.copy(
                templateName = loaded.name,
                isSymmetry = settings.symmetryTracking,
                requiredDevices = if (settings.symmetryTracking) settings.requiredActiveDevices else 1,
            )
        }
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
            is ExerciseSetupAction.SelectMeasuringDevice -> selectMeasuring(action.deviceId, MeasuringSelectionMethod.TAP)
            is ExerciseSetupAction.SimulateButtonPress -> simulator.simulateButtonPress(action.deviceId)
            ExerciseSetupAction.Start -> {
                val state = _uiState.value
                if (!state.canStart) return
                when (state.step) {
                    SetupStep.MOUNTING -> state.assignment?.let { issueStart(StartRequest(templateId, it)) }
                    SetupStep.CHOOSE_DEVICE -> state.measuringDeviceId?.let { issueStart(StartRequest(templateId, null, it)) }
                    else -> Unit
                }
            }
            ExerciseSetupAction.StartHandled -> _uiState.update { it.copy(startRequest = null) }
        }
    }

    private fun issueStart(request: StartRequest) {
        startIssued = true
        _uiState.update { it.copy(startRequest = request) }
    }

    private fun onButtonPress(deviceId: String) {
        when (_uiState.value.step) {
            SetupStep.MOUNTING -> {
                val method = if (isSimulatedDeviceId(deviceId)) SideAssignment.Method.SIMULATED_BUTTON else SideAssignment.Method.DEVICE_BUTTON
                assignRight(deviceId, method)
            }
            SetupStep.CHOOSE_DEVICE -> selectMeasuring(deviceId, MeasuringSelectionMethod.SIMULATED_BUTTON)
            else -> Unit
        }
    }

    /**
     * Potrząśnięcie działa tylko przy wyborze modułu pomiarowego. Przy montażu dwóch modułów do symetrii
     * użytkownik porusza oboma, więc potrząśnięcie przypisywałoby strony przypadkowo.
     */
    private fun onShake(deviceId: String) {
        if (_uiState.value.step == SetupStep.CHOOSE_DEVICE) selectMeasuring(deviceId, MeasuringSelectionMethod.SHAKE)
    }

    private fun selectMeasuring(deviceId: String, method: MeasuringSelectionMethod) {
        if (deviceId !in measuringCandidates()) return
        _uiState.update { it.copy(measuringDeviceId = deviceId, measuringMethod = method) }
        publish()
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

    /**
     * Moduły, które mogą mierzyć ćwiczenie bez symetrii: połączone i wymagane przez szablon,
     * a gdy żaden wymagany nie jest połączony (albo szablon żadnego nie wskazuje) – wszystkie połączone.
     * Ta sama reguła co wcześniej w treningu, żeby zachowanie się nie zmieniło.
     */
    private fun measuringCandidates(): List<String> {
        val required = template?.requiredDevices.orEmpty().map { it.id }.toSet()
        return connectedIds.filter { it in required }.ifEmpty { connectedIds }
    }

    private fun publish() {
        val loaded = template ?: return
        if (loaded.trainingPlan().settings.symmetryTracking) publishSymmetry() else publishSingle()
    }

    private fun publishSymmetry() {
        val pair = activePair()
        _uiState.update { state ->
            // Przypisanie ważne tylko dla tej samej pary aktywnych modułów.
            val assignment = state.assignment?.takeIf { pair != null && it.leftDeviceId in pair && it.rightDeviceId in pair }
            val devices = connectedIds.map { id -> deviceUi(id, side = assignment?.sideOf(id)) }
            state.copy(
                step = if (pair == null) SetupStep.NEEDS_DEVICES else SetupStep.MOUNTING,
                activeDevices = devices,
                assignment = assignment,
                canSimulateButton = simulator.isEnabled && devices.any { it.isSimulated },
            )
        }
    }

    private fun publishSingle() {
        if (startIssued) return
        val candidates = measuringCandidates()
        if (candidates.size == 1) {
            // Jeden moduł – nie ma czego wybierać, od razu do treningu.
            issueStart(StartRequest(templateId, assignment = null, measuringDeviceId = candidates.single()))
            return
        }
        _uiState.update { state ->
            // Wybór ważny tylko, dopóki ten moduł jest połączony.
            val selected = state.measuringDeviceId?.takeIf { it in candidates }
            val devices = candidates.map { id -> deviceUi(id, isMeasuring = id == selected) }
            state.copy(
                step = if (candidates.isEmpty()) SetupStep.NEEDS_DEVICES else SetupStep.CHOOSE_DEVICE,
                activeDevices = devices,
                measuringDeviceId = selected,
                measuringMethod = state.measuringMethod.takeIf { selected != null },
                canSimulateButton = simulator.isEnabled && devices.any { it.isSimulated },
            )
        }
    }

    private fun deviceUi(id: String, side: BodySide? = null, isMeasuring: Boolean = false) = SetupDeviceUi(
        id = id,
        name = names[id] ?: simulator.devices.value.firstOrNull { it.id == id }?.name ?: DEFAULT_DEVICE_NAME,
        shortId = if (isSimulatedDeviceId(id)) id else id.split(':').takeLast(2).joinToString(":", prefix = "…"),
        isSimulated = isSimulatedDeviceId(id),
        supportsButton = buttons.supportsButton(id),
        side = side,
        isMeasuring = isMeasuring,
    )

    private companion object {
        const val DEFAULT_DEVICE_NAME = "Moduł GIMU"
    }
}
