package com.example.zpi_android.ui.exercise.session

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.movement.DynamicsModule
import com.example.zpi_android.domain.module.movement.DynamicsState
import com.example.zpi_android.domain.module.movement.PauseModule
import com.example.zpi_android.domain.module.movement.PauseState
import com.example.zpi_android.domain.module.movement.RepCountState
import com.example.zpi_android.domain.module.movement.RepCounterModule
import com.example.zpi_android.domain.notification.ISoundNotifier
import com.example.zpi_android.ui.common.NavArgs
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Etapy ekranu treningu. */
enum class SessionPhase {
    LOADING,   // wczytywanie szablonu
    NOT_FOUND, // szablon nie istnieje / niedostępny
    READY,     // przerwa między seriami – czekamy na „Rozpocznij serię”
    IN_SET,    // trwa seria – podgląd na żywo
    FINISHED,  // wszystkie serie wykonane – podsumowanie
}

/** Wszystko, co pokazuje podgląd na żywo trwającej serii. */
data class LiveSetUiState(
    val setElapsedMs: Long = 0,
    val repCount: Int = 0,
    val isMoving: Boolean = false,
    /** Przyspieszenie ruchu w m/s² (moduł dynamiki). */
    val dynamics: Float = 0f,
    val peakDynamics: Float = 0f,
    val isPauseActive: Boolean = false,
    /** Czas trwającej pauzy albo – gdy pauza się skończyła – czas ostatniej pauzy. */
    val pauseElapsedMs: Long = 0,
    val isPauseOverThreshold: Boolean = false,
    val longestPauseMs: Long = 0,
    /** `false`, gdy któryś z używanych w serii modułów utracił połączenie. */
    val sensorsConnected: Boolean = true,
)

/** Wynik zakończonej serii. `null` = parametr nie był mierzony w tym szablonie. */
data class SetResult(
    val setNumber: Int,
    val plan: SetStep,
    val durationMs: Long,
    val reps: Int?,
    val peakDynamics: Float?,
    val longestPauseMs: Long?,
)

data class ExerciseSessionUiState(
    val phase: SessionPhase = SessionPhase.LOADING,
    val template: ExerciseTemplate? = null,
    val plan: TrainingPlan? = null,
    /** Indeks serii, która trwa albo zaraz się zacznie (0 = pierwsza). */
    val currentSetIndex: Int = 0,
    val live: LiveSetUiState = LiveSetUiState(),
    val results: List<SetResult> = emptyList(),
    val connectedDeviceIds: Set<String> = emptySet(),
    /** Nazwy modułów wymaganych przez szablon, które nie są teraz połączone. */
    val missingDeviceNames: List<String> = emptyList(),
    /** Komunikat dla użytkownika (np. błąd zapisu) – zamykany przyciskiem. */
    val message: String? = null,
    val isFinishing: Boolean = false,
    /** Zapis treningu się nie udał – ekran pyta: ponów / zamknij bez zapisu. */
    val saveFailed: Boolean = false,
    /** Flaga „ekran ma się zamknąć” – obsługiwana przez LaunchedEffect w Route. */
    val isClosed: Boolean = false,
) {
    val totalSets: Int get() = plan?.sets?.size ?: 0
    val currentSetNumber: Int get() = currentSetIndex + 1
    val currentPlan: SetStep? get() = plan?.sets?.getOrNull(currentSetIndex)
    val settings: TrackingSettingsStep get() = plan?.settings ?: TrackingSettingsStep()
    val canStartSet: Boolean get() = connectedDeviceIds.isNotEmpty()
}

sealed interface ExerciseSessionAction {
    data object StartSet : ExerciseSessionAction
    data object EndSet : ExerciseSessionAction
    data object FinishExercise : ExerciseSessionAction
    data object CloseWithoutSaving : ExerciseSessionAction
    data object DismissMessage : ExerciseSessionAction
}

/**
 * Przepływ danych w trakcie serii:
 *
 *   IBleSensorManager.imuDataFlow ──► ModuleService ──► RepCounterModule ─► StateFlow<RepCountState>
 *                                           ├──► DynamicsModule   ─► StateFlow<DynamicsState>  ──► ten ViewModel ──► UI
 *                                           └──► PauseModule      ─► StateFlow<PauseState>
 *
 * ViewModel nie analizuje próbek sam – rejestruje moduły (tylko te włączone w szablonie)
 * i przekłada ich stany na UiState. Dodatkowo pilnuje progu pauzy, dźwięku i zapisu treningu.
 *
 * ModuleService jest wspólny dla całej aplikacji (singleton z ModulesProvider), więc każda sesja
 * rejestruje moduły pod własnymi identyfikatorami i zawsze je po sobie wyrejestrowuje.
 */
@OptIn(ExperimentalTime::class)
@HiltViewModel
class ExerciseSessionViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val templateRepository: IExerciseTemplateRepository,
    private val exerciseRepository: IExerciseRepository,
    private val bleSensorManager: IBleSensorManager,
    private val moduleService: IModuleService,
    private val soundNotifier: ISoundNotifier,
    /** Zasięg aplikacji (DatabaseProvider) – do sprzątania modułów, gdy viewModelScope jest już anulowany. */
    private val applicationScope: CoroutineScope,
) : ViewModel() {

    private val templateId: String? = savedStateHandle[NavArgs.TEMPLATE_ID]

    private val _uiState = MutableStateFlow(ExerciseSessionUiState())
    val uiState: StateFlow<ExerciseSessionUiState> = _uiState.asStateFlow()

    /** Unikalne identyfikatory modułów tej sesji – ModuleService jest współdzielony z resztą aplikacji. */
    private val sessionKey = UUID.randomUUID().toString()
    private val moduleReps = "session-$sessionKey-reps"
    private val moduleDynamics = "session-$sessionKey-dynamics"
    private val modulePause = "session-$sessionKey-pause"

    private var setJob: Job? = null
    /** Wyrejestrowanie modułów po serii – następna seria czeka na jego zakończenie. */
    private var cleanupJob: Job? = null
    private var setStartedAtMs = 0L
    private var activeRoutes: Set<String> = emptySet()
    private var lastPauseCount = 0
    private var pauseAlertPlayed = false

    /** Próbki IMU zebrane w trakcie serii – zapisywane w ExerciseData przy zakończeniu treningu. */
    private val recordedSamples = ArrayList<ImuData>()

    private var exerciseId: String? = null
    private var exerciseCreatedAt: Instant? = null
    private var exerciseCreationJob: Job? = null

    /** Ostatni znany stan połączeń (pusty, dopóki BLE niczego nie zgłosi). */
    private var lastConnectionStates: Map<String, DeviceConnectionState> = emptyMap()

    init {
        viewModelScope.launch {
            val template = templateId?.let { id ->
                try {
                    templateRepository.getById(id)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    null
                }
            }
            _uiState.update { state ->
                if (template == null) {
                    state.copy(phase = SessionPhase.NOT_FOUND)
                } else {
                    state.copy(phase = SessionPhase.READY, template = template, plan = template.trainingPlan())
                        .withDevices(lastConnectionStates)
                }
            }
        }
        viewModelScope.launch {
            // BleSensorManager emituje stale tę samą (modyfikowaną) mapę – robimy kopię w chwili odbioru.
            bleSensorManager.connectionStatesFlow.collect { states ->
                val snapshot = states.toMap()
                lastConnectionStates = snapshot
                _uiState.update { it.withDevices(snapshot) }
            }
        }
    }

    fun onAction(action: ExerciseSessionAction) {
        when (action) {
            ExerciseSessionAction.StartSet -> startSet()
            ExerciseSessionAction.EndSet -> endSet()
            ExerciseSessionAction.FinishExercise -> finishExercise()
            ExerciseSessionAction.CloseWithoutSaving -> _uiState.update { it.copy(isClosed = true) }
            ExerciseSessionAction.DismissMessage -> _uiState.update { it.copy(message = null) }
        }
    }

    /** Uzupełnia stan o informacje z IDeviceManager: kto jest połączony, czego brakuje, czy seria nie straciła czujnika. */
    private fun ExerciseSessionUiState.withDevices(states: Map<String, DeviceConnectionState>): ExerciseSessionUiState {
        val connected = states.filterValues { it == DeviceConnectionState.DEVICE_STATE_CONNECTED }.keys
        val missing = template?.requiredDevices.orEmpty().filter { it.id !in connected }.map { it.name }
        val liveConnected = if (phase == SessionPhase.IN_SET) activeRoutes.all { it in connected } else true
        return copy(connectedDeviceIds = connected, missingDeviceNames = missing, live = live.copy(sensorsConnected = liveConnected))
    }

    /** Moduły, z których liczymy serię: wymagane przez szablon (jeśli są połączone), w przeciwnym razie wszystkie połączone. */
    private fun resolveRoutes(state: ExerciseSessionUiState): Set<String> {
        val required = state.template?.requiredDevices.orEmpty().map { it.id }.toSet()
        val requiredConnected = state.connectedDeviceIds intersect required
        return requiredConnected.ifEmpty { state.connectedDeviceIds }
    }

    private fun startSet() {
        val state = _uiState.value
        if (state.phase != SessionPhase.READY) return
        val template = state.template ?: return
        val routes = resolveRoutes(state)
        if (routes.isEmpty()) {
            _uiState.update { it.copy(message = "Brak połączonych modułów pomiarowych. Połącz czujnik w zakładce „Czujniki”.") }
            return
        }
        val settings = state.settings

        activeRoutes = routes
        setStartedAtMs = SystemClock.elapsedRealtime()
        lastPauseCount = 0
        pauseAlertPlayed = false
        _uiState.update { it.copy(phase = SessionPhase.IN_SET, live = LiveSetUiState()) }

        ensureExerciseRecord(template)

        val previousCleanup = cleanupJob
        setJob = viewModelScope.launch {
            previousCleanup?.join() // sprzątanie po poprzedniej serii musi się skończyć przed nową rejestracją

            // 1. Rejestracja modułów – tylko tych włączonych w szablonie. Rejestracja pod tym samym
            //    identyfikatorem podmienia moduł na nowy, więc każda seria startuje od zera.
            //    Czujnik nadaje cały czas od połączenia – moduły zaczynają liczyć od chwili rejestracji.
            val repsFlow = if (settings.repCounting) {
                moduleService.registerModule({ RepCounterModule() }, routes, moduleReps, RepCountState::class)
            } else null
            val dynamicsFlow = if (settings.movementDynamics) {
                moduleService.registerModule({ DynamicsModule() }, routes, moduleDynamics, DynamicsState::class)
            } else null
            val pauseFlow = if (settings.pauseTracking) {
                moduleService.registerModule({ PauseModule() }, routes, modulePause, PauseState::class)
            } else null

            // 2. Zbieranie stanów modułów → UiState.
            repsFlow?.let { flow ->
                launch {
                    flow.filterNotNull().collect { reps ->
                        _uiState.update { it.copy(live = it.live.copy(repCount = reps.count, isMoving = reps.isMoving)) }
                    }
                }
            }
            dynamicsFlow?.let { flow ->
                launch {
                    flow.filterNotNull().collect { dynamics ->
                        _uiState.update {
                            it.copy(live = it.live.copy(dynamics = dynamics.currentAcceleration, peakDynamics = dynamics.peakAcceleration))
                        }
                    }
                }
            }
            pauseFlow?.let { flow -> launch { flow.filterNotNull().collect { onPauseState(it, settings) } } }

            // 3. Nagrywanie surowych próbek serii do zapisu w ExerciseData.
            launch { bleSensorManager.imuDataFlow.filter { it.deviceId in routes }.collect { recordedSamples += it } }

            // 4. Zegar serii.
            launch {
                while (isActive) {
                    _uiState.update { it.copy(live = it.live.copy(setElapsedMs = SystemClock.elapsedRealtime() - setStartedAtMs)) }
                    delay(CLOCK_TICK_MS)
                }
            }
        }
    }

    /** Próg pauzy i dźwięk – logika prezentacji, więc należy do ViewModelu, nie do modułu analizy. */
    private fun onPauseState(pause: PauseState, settings: TrackingSettingsStep) {
        if (pause.pauseCount != lastPauseCount) {
            lastPauseCount = pause.pauseCount
            pauseAlertPlayed = false // nowa pauza = nowy sygnał
        }
        val overThreshold = pause.isPaused && pause.currentPauseMillis >= settings.pauseThresholdMillis
        if (overThreshold && !pauseAlertPlayed) {
            pauseAlertPlayed = true
            if (settings.pauseSoundAlert) soundNotifier.playPauseAlert()
        }
        _uiState.update {
            it.copy(
                live = it.live.copy(
                    isPauseActive = pause.isPaused,
                    pauseElapsedMs = if (pause.isPaused) pause.currentPauseMillis else pause.lastPauseMillis,
                    isPauseOverThreshold = overThreshold,
                    longestPauseMs = pause.longestPauseMillis,
                ),
            )
        }
    }

    private fun endSet() {
        val state = _uiState.value
        if (state.phase != SessionPhase.IN_SET) return
        val settings = state.settings

        setJob?.cancel()
        setJob = null
        cleanupJob = viewModelScope.launch { deregisterModules() }

        val live = state.live
        val result = SetResult(
            setNumber = state.currentSetNumber,
            plan = state.currentPlan ?: SetStep(),
            durationMs = SystemClock.elapsedRealtime() - setStartedAtMs,
            reps = live.repCount.takeIf { settings.repCounting },
            peakDynamics = live.peakDynamics.takeIf { settings.movementDynamics },
            longestPauseMs = live.longestPauseMs.takeIf { settings.pauseTracking },
        )
        val nextIndex = state.currentSetIndex + 1
        _uiState.update {
            it.copy(
                results = it.results + result,
                currentSetIndex = nextIndex,
                phase = if (nextIndex >= it.totalSets) SessionPhase.FINISHED else SessionPhase.READY,
                live = it.live.copy(sensorsConnected = true),
            )
        }
    }

    /** Przy pierwszej serii tworzymy rekord wykonania ćwiczenia (status IN_PROGRESS). */
    private fun ensureExerciseRecord(template: ExerciseTemplate) {
        if (exerciseCreationJob != null) return
        val createdAt = Clock.System.now()
        exerciseCreatedAt = createdAt
        exerciseCreationJob = viewModelScope.launch {
            try {
                exerciseId = exerciseRepository.upsert(
                    Exercise(
                        name = template.name,
                        description = template.description,
                        exerciseTemplate = template,
                        status = Exercise.Status.IN_PROGRESS,
                        createdAt = createdAt,
                    ),
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                // Pomiar trwa dalej – nie przerywamy treningu z powodu bazy.
                _uiState.update { it.copy(message = "Trening nie zostanie zapisany (${error.message})") }
            }
        }
    }

    private fun finishExercise() {
        if (_uiState.value.isFinishing) return
        if (_uiState.value.phase == SessionPhase.IN_SET) endSet()
        _uiState.update { it.copy(isFinishing = true, saveFailed = false) }

        viewModelScope.launch {
            cleanupJob?.join()
            exerciseCreationJob?.join()
            val state = _uiState.value
            val id = exerciseId
            val template = state.template
            val createdAt = exerciseCreatedAt
            if (id == null || template == null || createdAt == null) {
                // Nie rozpoczęto żadnej serii albo rekordu nie udało się utworzyć – nie ma czego aktualizować.
                _uiState.update { it.copy(isFinishing = false, isClosed = true) }
                return@launch
            }
            try {
                exerciseRepository.upsert(
                    Exercise(
                        id = id,
                        name = template.name,
                        description = template.description,
                        exerciseTemplate = template,
                        data = ExerciseData(imuSamples = recordedSamples.toList()),
                        status = if (state.results.isEmpty()) Exercise.Status.CANCELED else Exercise.Status.FINISHED,
                        createdAt = createdAt,
                        updatedAt = Clock.System.now(),
                    ),
                )
                _uiState.update { it.copy(isFinishing = false, isClosed = true) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update { it.copy(isFinishing = false, saveFailed = true, message = "Nie udało się zapisać treningu (${error.message})") }
            }
        }
    }

    /** Wyrejestrowuje moduły tej sesji (tylko te, które są zarejestrowane). */
    private suspend fun deregisterModules() {
        for (id in listOf(moduleReps, moduleDynamics, modulePause)) {
            try {
                if (moduleService.contains(id)) moduleService.deregisterModule(id)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                // Moduł mógł zostać usunięty w międzyczasie – nic do zrobienia.
            }
        }
    }

    override fun onCleared() {
        // Zamknięcie ekranu w trakcie serii (np. przez system): viewModelScope jest już anulowany,
        // a wspólny ModuleService nadal by liczył – sprzątamy w zasięgu aplikacji.
        applicationScope.launch { deregisterModules() }
        super.onCleared()
    }

    private companion object {
        const val CLOCK_TICK_MS = 200L
    }
}
