package com.example.zpi_android.ui.exercise.advanced

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.domain.exercise.AdvancedTrackingSettings
import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.modules.motion.MotionState
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import com.example.zpi_android.domain.module.modules.motion.velocity.VelocityMotionModule
import com.example.zpi_android.domain.module.movement.DynamicsModule
import com.example.zpi_android.domain.module.movement.DynamicsState
import com.example.zpi_android.domain.module.movement.PauseState
import com.example.zpi_android.domain.module.movement.RepCountState
import com.example.zpi_android.domain.module.pauseModule
import com.example.zpi_android.domain.module.repCounterModule
import com.example.zpi_android.domain.module.velocityTrackerSettings
import com.example.zpi_android.ui.common.NavArgs
import com.example.zpi_android.ui.exercise.formatPause
import com.example.zpi_android.ui.exercise.formatVelocity
import com.example.zpi_android.ui.exercise.session.VelocityStatusUi
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * Punkt wykresu podglądu.
 *
 * @property timeSeconds czas od uruchomienia modułów z bieżącymi ustawieniami (s)
 * @property velocity prędkość pionowa (m/s, w górę dodatnia; 0 bez wiarygodnej estymaty)
 * @property acceleration wygładzone przyspieszenie ruchu (m/s²) – ten sam sygnał, którego progi ustawiają suwaki
 */
data class PreviewPoint(val timeSeconds: Double, val velocity: Double, val acceleration: Double)

/** Stan ekranu „Testuj ustawienia”. */
data class TrackingPreviewUiState(
    /** Ustawienia aktualnie testowane (suwaki). */
    val settings: AdvancedTrackingSettings = AdvancedTrackingSettings(),
    /** Ustawienia z szablonu w chwili otwarcia ekranu. */
    val initial: AdvancedTrackingSettings = AdvancedTrackingSettings(),
    /** Liczba połączonych modułów (0 = podgląd nie ma danych). */
    val connectedDevices: Int = 0,
    /** Ostatnie ~[WINDOW_SECONDS] s sygnałów do wykresów. */
    val points: List<PreviewPoint> = emptyList(),
    /** Powtórzenia wykryte od ostatniej zmiany ustawień. */
    val repCount: Int = 0,
    /** Pauzy wykryte od ostatniej zmiany ustawień. */
    val pauseCount: Int = 0,
    /** Czy trwa pauza. */
    val isPaused: Boolean = false,
    /** Czy trwa ruch (powtórzenie w toku). */
    val isMoving: Boolean = false,
    /** Stan pomiaru prędkości. */
    val velocityStatus: VelocityStatusUi = VelocityStatusUi.CALIBRATING,
    /** Ostatnie zdarzenia (najnowsze na górze). */
    val events: List<String> = emptyList(),
    /** Ustawione po „Zapisz w szablonie” – ekran oddaje wynik do edytora i się zamyka. */
    val resultToReturn: AdvancedTrackingSettings? = null,
) {
    /** Czy ustawienia różnią się od tych z szablonu. */
    val hasChanges: Boolean get() = settings != initial

    /** Ustawienia do wykresów i podglądu: okno czasowe wykresu. */
    companion object {
        /** Szerokość okna wykresu (s). */
        const val WINDOW_SECONDS = 10.0
    }
}

/**
 * Ekran „Testuj ustawienia”: te same moduły co w treningu (licznik powtórzeń, pauzy, prędkość), zbudowane z suwaków,
 * działające na żywo na połączonych modułach. Każda zmiana suwaka (po krótkim uspokojeniu – 0,3 s) uruchamia moduły
 * od nowa z nowymi parametrami, więc od razu widać, czy pauzy i powtórzenia są dobrze wykrywane.
 *
 * Ustawienia przychodzą w argumencie trasy jako JSON ([NavArgs.ADVANCED_SETTINGS]); wynik wraca do edytora
 * przez `SavedStateHandle` poprzedniego ekranu (patrz [ADVANCED_RESULT_KEY]).
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class TrackingPreviewViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val moduleService: IModuleService,
    private val sensors: IBleSensorManager,
    /** Zasięg aplikacji (ten sam co w treningu) – do sprzątania modułów po zamknięciu ekranu. */
    private val applicationScope: CoroutineScope,
) : ViewModel() {

    private val initialSettings: AdvancedTrackingSettings =
        savedStateHandle.get<String>(NavArgs.ADVANCED_SETTINGS)
            ?.let { runCatching { PREVIEW_JSON.decodeFromString(AdvancedTrackingSettings.serializer(), it) }.getOrNull() }
            ?.coerced()
            ?: AdvancedTrackingSettings()

    private val _uiState = MutableStateFlow(TrackingPreviewUiState(settings = initialSettings, initial = initialSettings))
    /** Stan ekranu. */
    val uiState: StateFlow<TrackingPreviewUiState> = _uiState.asStateFlow()

    private val key = UUID.randomUUID().toString().take(8)
    private val moduleReps = "preview-$key-reps"
    private val modulePause = "preview-$key-pause"
    private val moduleVelocity = "preview-$key-velocity"
    private val moduleDynamics = "preview-$key-dynamics"
    private val allModules = listOf(moduleReps, modulePause, moduleVelocity, moduleDynamics)

    // Ostatnie wartości z modułów – próbkowane do wykresu stałym zegarem.
    private var latestVelocity = 0.0
    private var latestAcceleration = 0.0
    private val concentricSinceLastRep = ArrayList<Double>()

    init {
        val connected = sensors.connectionStatesFlow
            .map { states -> states.filterValues { it == DeviceConnectionState.DEVICE_STATE_CONNECTED }.keys.toSet() }
            .distinctUntilChanged()
        val settings = _uiState.map { it.settings }.distinctUntilChanged().debounce(SETTINGS_DEBOUNCE_MS)
        viewModelScope.launch {
            combine(settings, connected) { s, ids -> s to ids }.collectLatest { (s, ids) -> runPreview(s, ids) }
        }
    }

    /** Zmiana suwaka. */
    fun onSliderChange(key: String, value: Float) {
        _uiState.update { it.copy(settings = it.settings.withSlider(key, value)) }
    }

    /** Wszystkie suwaki na wartości domyślne. */
    fun onReset() {
        _uiState.update { it.copy(settings = AdvancedTrackingSettings()) }
    }

    /** „Zapisz w szablonie” – ekran odda ustawienia edytorowi. */
    fun onSave() {
        _uiState.update { it.copy(resultToReturn = it.settings) }
    }

    /** Uruchamia moduły z ustawieniami [settings] na modułach [deviceIds]; działa do następnej zmiany (collectLatest). */
    private suspend fun runPreview(settings: AdvancedTrackingSettings, deviceIds: Set<String>) {
        latestVelocity = 0.0
        latestAcceleration = 0.0
        concentricSinceLastRep.clear()
        _uiState.update {
            it.copy(
                connectedDevices = deviceIds.size,
                points = emptyList(),
                repCount = 0,
                pauseCount = 0,
                isPaused = false,
                isMoving = false,
                velocityStatus = VelocityStatusUi.CALIBRATING,
                events = listOf("Nowe ustawienia – kalibracja, trzymaj sztangę nieruchomo"),
            )
        }
        if (deviceIds.isEmpty()) {
            // Bez modułów nie ma czego liczyć – moduły z poprzedniego uruchomienia nie mogą liczyć w tle.
            allModules.forEach { id -> if (moduleService.contains(id)) moduleService.deregisterModule(id) }
            return
        }

        val reps = moduleService.registerModule({ settings.repCounterModule() }, deviceIds, moduleReps, RepCountState::class)
        val pauses = moduleService.registerModule({ settings.pauseModule() }, deviceIds, modulePause, PauseState::class)
        val velocity = moduleService.registerModule(
            { VelocityMotionModule(settings.velocityTrackerSettings()) }, deviceIds, moduleVelocity, MotionState::class,
        )
        val dynamics = moduleService.registerModule({ DynamicsModule() }, deviceIds, moduleDynamics, DynamicsState::class)
        val startedAt = SystemClock.elapsedRealtime()

        coroutineScope {
            launch { reps.filterNotNull().collect { onReps(it) } }
            launch { pauses.filterNotNull().collect { onPause(it) } }
            launch { velocity.filterNotNull().collect { onVelocity(it, deviceIds) } }
            launch { dynamics.filterNotNull().collect { latestAcceleration = it.currentAcceleration.toDouble() } }
            launch {
                while (isActive) {
                    val time = (SystemClock.elapsedRealtime() - startedAt) / 1_000.0
                    _uiState.update { state ->
                        val points = (state.points + PreviewPoint(time, latestVelocity, latestAcceleration))
                            .dropWhile { it.timeSeconds < time - TrackingPreviewUiState.WINDOW_SECONDS }
                        state.copy(points = points)
                    }
                    delay(CHART_TICK_MS)
                }
            }
        }
    }

    private fun onReps(reps: RepCountState) {
        val state = _uiState.value
        if (reps.count > state.repCount) {
            val mean = concentricSinceLastRep.takeIf { it.isNotEmpty() }?.average()
            concentricSinceLastRep.clear()
            val detail = mean?.let { " · śr. w górę ${formatVelocity(it.toFloat())} m/s" } ?: ""
            addEvent("Powtórzenie ${reps.count}$detail")
        }
        _uiState.update { it.copy(repCount = reps.count, isMoving = reps.isMoving) }
    }

    private fun onPause(pause: PauseState) {
        val state = _uiState.value
        if (pause.isPaused && !state.isPaused) addEvent("Pauza – start")
        if (!pause.isPaused && state.isPaused) addEvent("Pauza – koniec (${formatPause(pause.lastPauseMillis)})")
        _uiState.update { it.copy(pauseCount = pause.pauseCount, isPaused = pause.isPaused) }
    }

    private fun onVelocity(motion: MotionState, deviceIds: Set<String>) {
        val devices = deviceIds.mapNotNull { motion.devices[it] }
        val valid = devices.filter { it.estimationStatus == MotionStatus.TRACKING || it.estimationStatus == MotionStatus.STATIONARY }
        val status = when {
            valid.isNotEmpty() -> VelocityStatusUi.MEASURING
            devices.isEmpty() || devices.any { it.estimationStatus == MotionStatus.INITIALIZING } -> VelocityStatusUi.CALIBRATING
            else -> VelocityStatusUi.UNRELIABLE
        }
        latestVelocity = if (valid.isEmpty()) 0.0 else valid.map { it.velZ }.average()
        if (latestVelocity > CONCENTRIC_MIN_MS) concentricSinceLastRep += latestVelocity
        val previous = _uiState.value.velocityStatus
        if (status != previous) {
            when (status) {
                VelocityStatusUi.MEASURING -> if (previous == VelocityStatusUi.CALIBRATING) addEvent("Kalibracja zakończona")
                VelocityStatusUi.UNRELIABLE -> addEvent("Prędkość niepewna – zatrzymaj sztangę")
                VelocityStatusUi.CALIBRATING -> Unit
            }
            _uiState.update { it.copy(velocityStatus = status) }
        }
    }

    private fun addEvent(text: String) {
        _uiState.update { it.copy(events = (listOf(text) + it.events).take(MAX_EVENTS)) }
    }

    override fun onCleared() {
        // viewModelScope jest już anulowany, a wspólny ModuleService nadal by liczył – sprzątamy w zasięgu aplikacji.
        applicationScope.launch {
            allModules.forEach { id -> if (moduleService.contains(id)) moduleService.deregisterModule(id) }
        }
        super.onCleared()
    }

    private companion object {
        const val SETTINGS_DEBOUNCE_MS = 300L
        const val CHART_TICK_MS = 100L
        const val MAX_EVENTS = 8
        const val CONCENTRIC_MIN_MS = 0.05
    }
}

/** Klucz `SavedStateHandle` edytora, pod którym ekran podglądu oddaje ustawienia (JSON). */
const val ADVANCED_RESULT_KEY = "advancedSettingsResult"

/** JSON ustawień w argumencie trasy i w wyniku dla edytora. */
val PREVIEW_JSON: Json = Json { ignoreUnknownKeys = true }
