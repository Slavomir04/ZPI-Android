package com.example.zpi_android.ui.exercise.session

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.data.exercise.RecentExerciseResults
import com.example.zpi_android.data.settings.GuidePreferences
import com.example.zpi_android.data.simulation.ISimulatedUser
import com.example.zpi_android.data.simulation.isSimulatedDeviceId
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ConnectionGapRecord
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.MotionAnalysis
import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.RepSymmetryRecord
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.SymmetryRecord
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.domain.exercise.withSet
import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.charts.SetChartsBuilder
import com.example.zpi_android.domain.module.movement.DynamicsModule
import com.example.zpi_android.domain.module.movement.DynamicsState
import com.example.zpi_android.domain.module.movement.IPhaseMovementModuleFactory
import com.example.zpi_android.domain.module.movement.PauseState
import com.example.zpi_android.domain.module.movement.PhaseEngineStatus
import com.example.zpi_android.domain.module.movement.PhaseMovementModule
import com.example.zpi_android.domain.module.movement.PhaseMovementState
import com.example.zpi_android.domain.module.movement.RepCountState
import com.example.zpi_android.domain.module.movement.RestInterval
import com.example.zpi_android.domain.module.movement.SideDynamicsModule
import com.example.zpi_android.domain.module.movement.SideDynamicsState
import com.example.zpi_android.domain.module.velocityTrackerSettings
import com.example.zpi_android.domain.module.modules.motion.IMotionModule
import com.example.zpi_android.domain.module.modules.motion.MotionState
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import com.example.zpi_android.domain.module.modules.motion.velocity.VelocityAnalysis
import com.example.zpi_android.domain.module.modules.motion.velocity.VelocityMotionModule
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.symmetry.ISymmetryModuleFactory
import com.example.zpi_android.domain.module.symmetry.RepSymmetry
import com.example.zpi_android.domain.module.symmetry.SymmetryState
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
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Etapy ekranu treningu. */
enum class SessionPhase {
    LOADING,     // wczytywanie szablonu
    NOT_FOUND,   // szablon nie istnieje / niedostępny
    READY,       // przed pierwszą serią – czekamy na „Rozpocznij serię”
    PREPARING,   // przed serią: odliczanie, potem kalibracja w bezruchu (patrz SetPreparation)
    IN_SET,      // trwa seria – podgląd na żywo
    SET_SUMMARY, // podsumowanie właśnie zakończonej serii (z korektą) → kolejna seria albo podsumowanie ćwiczenia
}

/** Wszystko, co pokazuje podgląd na żywo trwającej serii. */
data class LiveSetUiState(
    /** Czas trwania serii (ms). */
    val setElapsedMs: Long = 0,
    /** Liczba wykrytych powtórzeń. */
    val repCount: Int = 0,
    /** Czy trwa ruch (powtórzenie w toku). */
    val isMoving: Boolean = false,
    /** Przyspieszenie ruchu w m/s² (moduł dynamiki). */
    val dynamics: Float = 0f,
    /** Najwyższe przyspieszenie w serii (m/s²). */
    val peakDynamics: Float = 0f,
    /** Bieżąca prędkość pionowa sztangi (m/s, w górę dodatnia) – średnia modułów z wiarygodną estymatą. */
    val velocity: Float = 0f,
    /** Najwyższa prędkość w górę w serii (m/s). */
    val peakVelocity: Float = 0f,
    /** Stan pomiaru prędkości: kalibracja na starcie / pomiar / chwilowo niewiarygodny. */
    val velocityStatus: VelocityStatusUi = VelocityStatusUi.CALIBRATING,
    /** Czy trwa pauza. */
    val isPauseActive: Boolean = false,
    /** Czas trwającej pauzy albo – gdy pauza się skończyła – czas ostatniej pauzy. */
    val pauseElapsedMs: Long = 0,
    /** Czy pauza przekroczyła próg z szablonu – stoper mruga na czerwono. */
    val isPauseOverThreshold: Boolean = false,
    /** Najdłuższa pauza w serii (ms). */
    val longestPauseMs: Long = 0,
    /** Który silnik liczy powtórzenia i pauzy; `null`, gdy seria ich nie liczy. */
    val movementEngine: PhaseEngineStatus? = null,
    /** Stan połączenia z modułami serii: przerwy, odliczanie, czy pomiar trwa z pozostałych modułów. */
    val connection: LiveConnectionUi = LiveConnectionUi(),
    // --- tryb symetrii ---
    /** Przyspieszenie lewego / prawego modułu (m/s², bez grawitacji) – słupki. */
    val leftAcceleration: Float = 0f,
    /** Przyspieszenie prawego modułu (m/s², bez grawitacji). */
    val rightAcceleration: Float = 0f,
    /** Najwyższe przyspieszenie lewego modułu w serii (m/s²). */
    val peakLeft: Float = 0f,
    /** Najwyższe przyspieszenie prawego modułu w serii (m/s²). */
    val peakRight: Float = 0f,
    /** Wynik ostatniego zakończonego powtórzenia – poziomica trzyma go do następnego. */
    val lastRepSymmetry: RepSymmetry? = null,
    /** Czy wynik symetrii pochodzi z modułu testowego. */
    val symmetryIsTest: Boolean = false,
) {
    /** `false`, gdy któryś z używanych w serii modułów nie jest teraz połączony. */
    val sensorsConnected: Boolean get() = connection.lostDevices.isEmpty()
}

/** Przygotowanie serii (odliczanie i kalibracja) do pokazania na ekranie. */
data class PreparationUi(
    /** Etap: odliczanie albo kalibracja. */
    val stage: SetPreparation.Stage = SetPreparation.Stage.COUNTDOWN,
    /** Ile zostało odliczania (ms). */
    val countdownRemainingMs: Long = 0,
    /** Postęp kalibracji 0..1. */
    val calibrationProgress: Float = 0f,
    /** Czas kalibracji (ms) – do opisu „stój nieruchomo przez N s”. */
    val calibrationMillis: Long = SetPreparation.DEFAULT_CALIBRATION_MILLIS,
    /** Ile razy ruch przerwał kalibrację. */
    val restarts: Int = 0,
    /** Któryś moduł serii nie nadaje – kalibracja czeka na dane. */
    val waitingForData: Boolean = false,
)

/** Stan pomiaru prędkości na żywo. */
enum class VelocityStatusUi {
    /** Moduł kalibruje się – sztanga musi chwilę stać nieruchomo (start serii, powrót po przerwie). */
    CALIBRATING,
    /** Prędkość mierzona. */
    MEASURING,
    /** Estymata niewiarygodna (długi ruch bez zatrzymania, przerwa w danych) – wraca w najbliższym bezruchu. */
    UNRELIABLE,
}

/**
 * Moduł, z którym seria straciła połączenie.
 *
 * @property deviceId identyfikator modułu
 * @property label opis dla użytkownika („lewy moduł”, „moduł pomiarowy”…)
 * @property remainingSeconds ile sekund zostało z okna oczekiwania (0 po jego upływie)
 * @property gaveUp czy okno oczekiwania minęło
 */
data class LostDeviceUi(val deviceId: String, val label: String, val remainingSeconds: Int, val gaveUp: Boolean)

/** Połączenie z modułami w trwającej serii – patrz [ConnectionWatchdog]. */
data class LiveConnectionUi(
    /** Moduły bez połączenia (w trakcie ponownego łączenia albo po upływie okna). */
    val lostDevices: List<LostDeviceUi> = emptyList(),
    /** Czy pomiar trwa – przynajmniej jeden moduł serii jest połączony. */
    val measuringContinues: Boolean = true,
    /** Tryb symetrii: wynik symetrii wstrzymany, bo brakuje jednej strony. */
    val symmetryPaused: Boolean = false,
    /** Połączenie właśnie wróciło – krótki komunikat potwierdzenia. */
    val justRestored: Boolean = false,
) {
    /** Żaden moduł nie mierzy i okno oczekiwania minęło – użytkownik decyduje: czekać dalej czy zakończyć serię. */
    val awaitingDecision: Boolean get() = !measuringContinues && lostDevices.isNotEmpty() && lostDevices.all { it.gaveUp }
}

/** Stan ekranu treningu. */
data class ExerciseSessionUiState(
    /** Etap ekranu. */
    val phase: SessionPhase = SessionPhase.LOADING,
    /** Szablon ćwiczenia; `null` przed wczytaniem. */
    val template: ExerciseTemplate? = null,
    /** Plan treningu z szablonu; `null` przed wczytaniem. */
    val plan: TrainingPlan? = null,
    /** Indeks serii, która trwa albo zaraz się zacznie (0 = pierwsza). */
    val currentSetIndex: Int = 0,
    /** Podgląd na żywo trwającej serii. */
    val live: LiveSetUiState = LiveSetUiState(),
    /** Przygotowanie serii (tylko w [SessionPhase.PREPARING]). */
    val preparation: PreparationUi? = null,
    /** Wykresy zakończonych serii (te same, które trafiają do DATA). */
    val charts: ExerciseCharts = ExerciseCharts(),
    /** Okno z instrukcją montażu przed pierwszą serią (ćwiczenie z jednym modułem, dopóki nie wyłączono). */
    val showMountingGuide: Boolean = false,
    /** Zakończone serie (z korektami) – te same rekordy, które trafiają do wyniku ćwiczenia. */
    val results: List<SetRecord> = emptyList(),
    /** Identyfikatory połączonych modułów. */
    val connectedDeviceIds: Set<String> = emptySet(),
    /** Nazwy modułów wymaganych przez szablon, które nie są teraz połączone. */
    val missingDeviceNames: List<String> = emptyList(),
    /** Przypisanie modułów do stron (ćwiczenie z symetrią, ustalone na ekranie przygotowania). */
    val sideAssignment: SideAssignment? = null,
    /** Moduł pomiarowy w ćwiczeniu bez symetrii (wybrany na ekranie przygotowania); `null` = dowolny połączony. */
    val measuringDeviceId: String? = null,
    /** Komunikat dla użytkownika (np. błąd zapisu) – zamykany przyciskiem. */
    val message: String? = null,
    /** Czy trwa zapis ćwiczenia. */
    val isFinishing: Boolean = false,
    /** Zapis treningu się nie udał – ekran pyta: ponów / zamknij bez zapisu. */
    val saveFailed: Boolean = false,
    /** Ekran ma się zamknąć bez podsumowania (np. nie wykonano żadnej serii). */
    val isClosed: Boolean = false,
    /** Ćwiczenie zapisane – ekran przechodzi do jego podsumowania. */
    val finishedExerciseId: String? = null,
) {
    /** Liczba zaplanowanych serii. */
    val totalSets: Int get() = plan?.sets?.size ?: 0
    /** Numer bieżącej serii, od 1. */
    val currentSetNumber: Int get() = currentSetIndex + 1
    /** Plan bieżącej serii; `null`, gdy wykonano już wszystkie zaplanowane. */
    val currentPlan: SetStep? get() = plan?.sets?.getOrNull(currentSetIndex)
    /** Mierzone parametry z szablonu. */
    val settings: TrackingSettingsStep get() = plan?.settings ?: TrackingSettingsStep()
    /** Z symetrią potrzebne są oba przypisane moduły, bez niej – wybrany moduł pomiarowy (albo dowolny połączony). */
    val canStartSet: Boolean
        get() = sideAssignment?.let { it.leftDeviceId in connectedDeviceIds && it.rightDeviceId in connectedDeviceIds }
            ?: measuringDeviceId?.let { it in connectedDeviceIds }
            ?: connectedDeviceIds.isNotEmpty()
    /** Czy którykolwiek połączony moduł jest symulowany – ekran pokazuje wtedy oznaczenie trybu testowego. */
    val usesSimulatedDevices: Boolean get() = connectedDeviceIds.any(::isSimulatedDeviceId)
    /** Podgląd na żywo w trybie symetrii (słupki + poziomica zamiast speedometera). */
    val isSymmetryMode: Boolean get() = settings.symmetryTracking && sideAssignment != null
    /** Czy po zakończonej serii są jeszcze zaplanowane kolejne. */
    val hasMoreSets: Boolean get() = currentSetIndex < totalSets
    /** Seria pokazywana w podsumowaniu serii (ostatnio zakończona). */
    val lastResult: SetRecord? get() = results.lastOrNull()
}

/** Zdarzenia z ekranu treningu. */
sealed interface ExerciseSessionAction {
    /** Rozpoczęcie serii – z ekranu startowego albo „Rozpocznij kolejną serię” z podsumowania serii. */
    data object StartSet : ExerciseSessionAction
    /** Pominięcie reszty odliczania przed serią – od razu kalibracja. */
    data object SkipCountdown : ExerciseSessionAction
    /** Rezygnacja z serii w trakcie przygotowania – powrót do stanu sprzed „Rozpocznij serię”. */
    data object CancelPreparation : ExerciseSessionAction
    /** Zakończenie serii – ekran przechodzi do jej podsumowania. */
    data object EndSet : ExerciseSessionAction
    /** Zapis ćwiczenia i przejście do podsumowania (także „Zakończ ćwiczenie” w dowolnym momencie). */
    data object FinishExercise : ExerciseSessionAction
    /** Zamknięcie treningu bez zapisu (po nieudanym zapisie). */
    data object CloseWithoutSaving : ExerciseSessionAction
    /** Zamknięcie komunikatu. */
    data object DismissMessage : ExerciseSessionAction
    /**
     * Ręczna korekta serii: `null` = brak korekty (wartość wykryta / z planu).
     *
     * @property setNumber numer serii, od 1
     * @property reps poprawiona liczba powtórzeń
     * @property weightKg poprawiony ciężar (kg)
     */
    data class CorrectSet(val setNumber: Int, val reps: Int?, val weightKg: Double?) : ExerciseSessionAction
    /** Potwierdzenie, że ekran przeszedł do podsumowania. */
    data object FinishedHandled : ExerciseSessionAction
    /** „Czekaj dalej” po upływie okna oczekiwania na moduł – nowe okno [ConnectionWatchdog.DEFAULT_GRACE_MS]. */
    data object KeepWaitingForSensor : ExerciseSessionAction
    /**
     * Zamknięcie instrukcji montażu.
     * @property dontShowAgain zaznaczone „Nie pokazuj więcej”
     */
    data class DismissMountingGuide(val dontShowAgain: Boolean) : ExerciseSessionAction
}

/**
 * Przepływ danych w trakcie serii:
 *
 *   IBleSensorManager.imuDataFlow ──► ModuleService ──► PhaseMovementModule (silnik faz HMM: powtórzenia + pauzy)
 *                                           │            + DynamicsModule, VelocityMotionModule (prędkość)
 *                                           │            + w trybie symetrii: SideDynamicsModule, moduł symetrii
 *                                           └──► StateFlow-y stanów modułów ──► ten ViewModel ──► UI
 *
 * ViewModel nie analizuje próbek sam – rejestruje moduły wynikające z szablonu ([TrackingSettingsStep.requiredAnalyses],
 * czyli także te, które są potrzebne innym metrykom, choć niewidoczne) i przekłada ich stany na UiState.
 * Po każdej serii składa jej wynik ([SetRecord]) i zapisuje postęp ćwiczenia (wynik w [Exercise.result]).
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
    /** Symulowany ćwiczący – w symulatorze stoi nieruchomo w trakcie kalibracji. */
    private val simulatedUser: ISimulatedUser,
    /** Czy pokazywać instrukcję montażu (lokalne ustawienie telefonu). */
    private val guidePreferences: GuidePreferences,
    private val symmetryModules: ISymmetryModuleFactory,
    /** Powtórzenia i pauzy z faz silnika Sławka – patrz di/PhaseEngineBinding.kt. */
    private val phaseMovementModules: IPhaseMovementModuleFactory,
    private val recentResults: RecentExerciseResults,
    /** Zasięg aplikacji – sprzątanie modułów musi się wykonać także po zamknięciu ekranu. */
    private val applicationScope: CoroutineScope,
) : ViewModel() {

    private val templateId: String? = savedStateHandle[NavArgs.TEMPLATE_ID]

    /** Przypisanie stron z argumentów trasy (tylko po ekranie przygotowania ćwiczenia z symetrią). */
    private val sideAssignment: SideAssignment? = run {
        val left: String? = savedStateHandle[NavArgs.LEFT_DEVICE]
        val right: String? = savedStateHandle[NavArgs.RIGHT_DEVICE]
        val method: String? = savedStateHandle[NavArgs.SIDE_METHOD]
        if (left == null || right == null || left == right) return@run null
        val parsedMethod = SideAssignment.Method.entries.firstOrNull { it.name == method } ?: SideAssignment.Method.MANUAL
        SideAssignment(leftDeviceId = left, rightDeviceId = right, method = parsedMethod)
    }

    /** Moduł pomiarowy z argumentów trasy (ćwiczenie bez symetrii, gdy połączonych było kilka). */
    private val measuringDeviceId: String? = savedStateHandle.get<String>(NavArgs.MEASURING_DEVICE)?.takeIf { sideAssignment == null }

    private val _uiState = MutableStateFlow(ExerciseSessionUiState(sideAssignment = sideAssignment, measuringDeviceId = measuringDeviceId))
    /** Stan ekranu treningu. */
    val uiState: StateFlow<ExerciseSessionUiState> = _uiState.asStateFlow()

    /** Unikalne identyfikatory modułów tej sesji – ModuleService jest współdzielony z resztą aplikacji. */
    private val sessionKey = UUID.randomUUID().toString()
    /** Powtórzenia i pauzy z silnika faz. */
    private val moduleMovement = "session-$sessionKey-movement"
    private val moduleDynamics = "session-$sessionKey-dynamics"
    private val moduleSides = "session-$sessionKey-sides"
    private val moduleSymmetry = "session-$sessionKey-symmetry"
    private val moduleVelocity = "session-$sessionKey-velocity"
    private val allModules = listOf(moduleMovement, moduleDynamics, moduleSides, moduleSymmetry, moduleVelocity)

    private var setJob: Job? = null
    /** Odliczanie i kalibracja przed serią. */
    private var preparationJob: Job? = null
    private var preparation: SetPreparation? = null
    /** Etap ekranu sprzed „Rozpocznij serię” – wracamy do niego po rezygnacji w trakcie przygotowania. */
    private var phaseBeforePreparation = SessionPhase.READY
    /** Początek kalibracji (elapsedRealtime) – od tej chwili liczą się czasy modułów i zapis próbek serii. */
    private var calibrationStartedAtMs = 0L
    /** Ile ms trwała kalibracja w bieżącej serii (patrz [SetRecord.calibrationOffsetMs]). */
    private var calibrationOffsetMs = 0L
    /** Wyrejestrowanie modułów po serii – następna seria czeka na jego zakończenie. */
    private var cleanupJob: Job? = null
    private var setStartedAtMs = 0L
    private var setStartedAtEpochMs = 0L
    private var activeRoutes: Set<String> = emptySet()
    private var lastPauseCount = 0
    private var pauseAlertPlayed = false

    // Ostatnie stany modułów bieżącej serii – z nich powstaje SetRecord po „Zakończ serię”.
    private var repsState: RepCountState? = null
    /** Ostatni stan silnika faz – odcinki bezruchu do prędkości po serii, faza do zerowania prędkości na żywo. */
    private var movementState: PhaseMovementState? = null
    private var lastMovementPhase = MovementPhase.UNKNOWN
    private var dynamicsState: DynamicsState? = null
    private var pauseState: PauseState? = null
    private var sideState: SideDynamicsState? = null
    private var symmetryState: SymmetryState? = null

    /**
     * Surowe próbki IMU bieżącej serii – tylko w pamięci, do policzenia prędkości i wykresów po jej końcu.
     * Do bazy trafiają same wykresy ([charts]), a próbki są czyszczone po każdej serii.
     */
    private val recordedSamples = ArrayList<ImuData>()
    /** Wykresy zakończonych serii – zapisywane w DATA razem z postępem ćwiczenia. */
    private var charts = ExerciseCharts()
    private var setSamplesFrom = 0

    private var exerciseId: String? = null
    private var exerciseCreatedAt: Instant? = null
    private var exerciseCreationJob: Job? = null
    /** Wynik ćwiczenia budowany seria po serii. */
    private var result: ExerciseResult? = null
    /** Zapisy wykonujemy po kolei – późniejszy stan nie może zostać nadpisany wcześniejszym. */
    private val saveMutex = Mutex()

    /** Ostatni znany stan połączeń (pusty, dopóki BLE niczego nie zgłosi). */
    private var lastConnectionStates: Map<String, DeviceConnectionState> = emptyMap()

    /** Ponowne łączenie z modułami serii (okno 10 s, zegar serii biegnie dalej). */
    private val watchdog = ConnectionWatchdog(
        nowMs = SystemClock::elapsedRealtime,
        connect = { deviceId -> bleSensorManager.connect(deviceId) },
    )
    /** Do kiedy (elapsedRealtime) pokazywać „Połączenie przywrócone”. */
    private var restoredUntilMs = 0L

    // Symetria przy przerwie w połączeniu: wyniki sprzed przerwy zostają, moduł startuje od nowa po powrocie
    // (inaczej parowałby n-te powtórzenie lewej strony z n-tym prawej mimo powtórzeń „zgubionych” w przerwie).
    private var symmetryJob: Job? = null
    private var symmetryPaused = false
    private var symmetryRepsBeforeRestart: List<RepSymmetry> = emptyList()
    private var symmetryRepOffset = 0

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
                    val plan = template.trainingPlan()
                    state.copy(
                        phase = SessionPhase.READY,
                        template = template,
                        plan = plan,
                        showMountingGuide = !plan.settings.symmetryTracking && !guidePreferences.isSingleModuleGuideHidden,
                    ).withDevices(lastConnectionStates)
                }
            }
        }
        viewModelScope.launch {
            // BleSensorManager emituje stale tę samą (modyfikowaną) mapę – robimy kopię w chwili odbioru.
            bleSensorManager.connectionStatesFlow.collect { states ->
                val snapshot = states.toMap()
                lastConnectionStates = snapshot
                val outagesChanged = watchdog.onStates(snapshot)
                _uiState.update { it.withDevices(snapshot) }
                if (_uiState.value.phase == SessionPhase.IN_SET) refreshConnection(restored = outagesChanged && watchdog.activeOutages.size < lostCount())
            }
        }
    }

    /** Obsługuje zdarzenie [action] z ekranu treningu. */
    fun onAction(action: ExerciseSessionAction) {
        when (action) {
            ExerciseSessionAction.StartSet -> startSet()
            ExerciseSessionAction.SkipCountdown -> preparation?.let { handlePreparation(it.skipCountdown(SystemClock.elapsedRealtime())) }
            ExerciseSessionAction.CancelPreparation -> cancelPreparation()
            ExerciseSessionAction.EndSet -> endSet()
            ExerciseSessionAction.FinishExercise -> finishExercise()
            ExerciseSessionAction.CloseWithoutSaving -> _uiState.update { it.copy(isClosed = true) }
            ExerciseSessionAction.DismissMessage -> _uiState.update { it.copy(message = null) }
            is ExerciseSessionAction.CorrectSet -> correctSet(action)
            ExerciseSessionAction.FinishedHandled -> _uiState.update { it.copy(finishedExerciseId = null) }
            is ExerciseSessionAction.DismissMountingGuide -> {
                if (action.dontShowAgain) guidePreferences.hideSingleModuleGuide()
                _uiState.update { it.copy(showMountingGuide = false) }
            }
            ExerciseSessionAction.KeepWaitingForSensor -> {
                watchdog.extendGrace()
                refreshConnection()
            }
        }
    }

    /** Uzupełnia stan o informacje z IBleSensorManager: kto jest połączony i czego brakuje. */
    private fun ExerciseSessionUiState.withDevices(states: Map<String, DeviceConnectionState>): ExerciseSessionUiState {
        val connected = states.filterValues { it == DeviceConnectionState.DEVICE_STATE_CONNECTED }.keys
        val missing = template?.requiredDevices.orEmpty().filter { it.id !in connected }.map { it.name }
        return copy(connectedDeviceIds = connected, missingDeviceNames = missing)
    }

    /** Liczba modułów bez połączenia pokazywana teraz w UI (do wykrycia, że któryś wrócił). */
    private fun lostCount(): Int = _uiState.value.live.connection.lostDevices.size

    /**
     * Przekłada stan [watchdog] na UI i – w trybie symetrii – wstrzymuje / wznawia wynik symetrii.
     *
     * @param restored czy właśnie wrócił któryś moduł (krótki komunikat „Połączenie przywrócone”)
     */
    private fun refreshConnection(restored: Boolean = false) {
        val state = _uiState.value
        if (state.phase != SessionPhase.IN_SET) return
        val now = SystemClock.elapsedRealtime()
        if (restored) restoredUntilMs = now + RESTORED_MESSAGE_MS
        val sides = state.sideAssignment?.takeIf { state.settings.symmetryTracking }
        val lost = watchdog.activeOutages.map { outage ->
            LostDeviceUi(
                deviceId = outage.deviceId,
                label = deviceLabel(outage.deviceId, sides),
                remainingSeconds = ((outage.remainingMs(now) + 999) / 1_000).toInt(),
                gaveUp = outage.gaveUp(now),
            )
        }

        if (sides != null) {
            val sideMissing = lost.any { it.deviceId == sides.leftDeviceId || it.deviceId == sides.rightDeviceId }
            if (sideMissing && !symmetryPaused) pauseSymmetry()
            if (!sideMissing && symmetryPaused) resumeSymmetry(sides)
        }

        _uiState.update {
            it.copy(
                live = it.live.copy(
                    connection = LiveConnectionUi(
                        lostDevices = lost,
                        measuringContinues = watchdog.anyWatchedConnected,
                        symmetryPaused = symmetryPaused,
                        justRestored = lost.isEmpty() && now < restoredUntilMs,
                    ),
                    lastRepSymmetry = if (symmetryPaused) null else it.live.lastRepSymmetry,
                    // Bez żadnego modułu nie ma bieżącej wartości – nie trzymamy na wskaźniku ostatniego odczytu.
                    dynamics = if (watchdog.anyWatchedConnected) it.live.dynamics else 0f,
                    isMoving = if (watchdog.anyWatchedConnected) it.live.isMoving else false,
                    velocity = if (watchdog.anyWatchedConnected) it.live.velocity else 0f,
                ),
            )
        }
    }

    private fun deviceLabel(deviceId: String, sides: SideAssignment?): String = when (sides?.sideOf(deviceId)) {
        BodySide.LEFT -> "lewy moduł"
        BodySide.RIGHT -> "prawy moduł"
        null -> if (activeRoutes.size <= 1) "moduł pomiarowy" else "moduł ${shortId(deviceId)}"
    }

    private fun shortId(id: String): String = if (isSimulatedDeviceId(id)) id else id.split(':').takeLast(2).joinToString(":", prefix = "…")

    /**
     * Prędkość na żywo: średnia prędkości pionowej modułów serii z wiarygodną estymatą.
     * Gdy żadnej nie ma – kalibracja (moduł jeszcze nie skalibrowany) albo „niewiarygodne”.
     */
    private fun onMotionState(motion: MotionState) {
        val devices = activeRoutes.mapNotNull { motion.devices[it] }
        val valid = devices.filter { it.estimationStatus == MotionStatus.TRACKING || it.estimationStatus == MotionStatus.STATIONARY }
        val status = when {
            valid.isNotEmpty() -> VelocityStatusUi.MEASURING
            devices.isEmpty() || devices.any { it.estimationStatus == MotionStatus.INITIALIZING } -> VelocityStatusUi.CALIBRATING
            else -> VelocityStatusUi.UNRELIABLE
        }
        val velocity = if (valid.isEmpty()) 0f else valid.map { it.velZ }.average().toFloat()
        _uiState.update {
            it.copy(
                live = it.live.copy(
                    velocity = velocity,
                    peakVelocity = maxOf(it.live.peakVelocity, velocity),
                    velocityStatus = status,
                ),
            )
        }
    }

    /** Brakuje jednej strony: zachowujemy dotychczasowe wyniki symetrii i przestajemy zbierać nowe. */
    private fun pauseSymmetry() {
        symmetryPaused = true
        symmetryJob?.cancel()
        symmetryJob = null
        symmetryRepsBeforeRestart = symmetryState?.reps.orEmpty()
    }

    /**
     * Obie strony znów połączone: moduł symetrii startuje od zera (świeże parowanie stron),
     * a jego powtórzenia numerujemy dalej – od liczby powtórzeń wykrytych do tej chwili.
     */
    private fun resumeSymmetry(sides: SideAssignment) {
        symmetryPaused = false
        val lastNumber = symmetryRepsBeforeRestart.maxOfOrNull { it.repNumber } ?: 0
        symmetryRepOffset = maxOf(repsState?.count ?: 0, lastNumber)
        startSymmetryModule(sides, activeRoutes)
    }

    /** Rejestruje (albo podmienia) moduł symetrii i zbiera jego wyniki, doklejając je do wyników sprzed przerwy. */
    private fun startSymmetryModule(sides: SideAssignment, routes: Set<String>) {
        symmetryJob?.cancel()
        symmetryJob = viewModelScope.launch {
            val flow = moduleService.registerModule({ symmetryModules.create(sides) }, routes, moduleSymmetry, SymmetryState::class)
            flow.filterNotNull().collect { symmetry ->
                val renumbered = symmetry.reps.map { it.copy(repNumber = it.repNumber + symmetryRepOffset) }
                val combined = symmetry.copy(reps = symmetryRepsBeforeRestart + renumbered)
                symmetryState = combined
                _uiState.update { it.copy(live = it.live.copy(lastRepSymmetry = combined.lastRep, symmetryIsTest = combined.isTestResult)) }
            }
        }
    }

    /**
     * Moduły, z których liczymy serię:
     * - z symetrią: dokładnie lewy i prawy z przypisania,
     * - bez, z wybranym modułem pomiarowym: tylko on,
     * - bez wyboru: wymagane przez szablon (jeśli są połączone), w przeciwnym razie wszystkie połączone.
     */
    private fun resolveRoutes(state: ExerciseSessionUiState): Set<String> {
        state.sideAssignment?.takeIf { state.settings.symmetryTracking }?.let { sides ->
            return setOf(sides.leftDeviceId, sides.rightDeviceId) intersect state.connectedDeviceIds
        }
        state.measuringDeviceId?.let { measuring ->
            return setOf(measuring) intersect state.connectedDeviceIds
        }
        val required = state.template?.requiredDevices.orEmpty().map { it.id }.toSet()
        val requiredConnected = state.connectedDeviceIds intersect required
        return requiredConnected.ifEmpty { state.connectedDeviceIds }
    }

    private fun startSet() {
        val state = _uiState.value
        if (state.phase != SessionPhase.READY && !(state.phase == SessionPhase.SET_SUMMARY && state.hasMoreSets)) return
        if (state.isFinishing) return
        val template = state.template ?: return
        val routes = resolveRoutes(state)
        if (routes.isEmpty() || !state.canStartSet) {
            _uiState.update {
                it.copy(
                    message = if (state.isSymmetryMode) {
                        "Połącz oba przypisane moduły (lewy i prawy), aby rozpocząć serię."
                    } else if (state.measuringDeviceId != null) {
                        "Wybrany moduł pomiarowy nie jest połączony. Połącz go ponownie, aby rozpocząć serię."
                    } else {
                        "Brak połączonych modułów pomiarowych. Połącz czujnik w zakładce „Czujniki”."
                    },
                )
            }
            return
        }
        activeRoutes = routes
        phaseBeforePreparation = state.phase
        val settings = state.settings
        val setPreparation = SetPreparation(countdownSeconds = settings.prepCountdownSeconds, deviceIds = routes)
        preparation = setPreparation
        _uiState.update { it.copy(phase = SessionPhase.PREPARING, preparation = PreparationUi(), live = LiveSetUiState(), message = null) }

        ensureExerciseRecord(template, state)

        // Odliczanie i kalibracja: zegar co PREPARATION_TICK_MS + próbki modułów serii (bezruch / ruch).
        preparationJob = viewModelScope.launch {
            launch {
                bleSensorManager.imuDataFlow.filter { it.deviceId in routes }.collect { sample ->
                    handlePreparation(setPreparation.onSample(sample, SystemClock.elapsedRealtime()))
                }
            }
            handlePreparation(setPreparation.start(SystemClock.elapsedRealtime()))
            while (isActive && setPreparation.stage != SetPreparation.Stage.DONE) {
                handlePreparation(setPreparation.tick(SystemClock.elapsedRealtime()))
                publishPreparation(setPreparation)
                delay(PREPARATION_TICK_MS)
            }
        }
    }

    /** Reakcja na zdarzenia przygotowania serii: dźwięki, start modułów, restart po ruchu, start serii. */
    private fun handlePreparation(events: List<SetPreparation.Event>) {
        val settings = _uiState.value.settings
        for (event in events) {
            when (event) {
                is SetPreparation.Event.CountdownTick -> if (settings.preparationSounds) soundNotifier.playCountdownTick()
                SetPreparation.Event.CalibrationStarted -> {
                    if (settings.preparationSounds) soundNotifier.playCalibrationStart()
                    // Symulowany ćwiczący posłucha polecenia – na prawdziwych modułach nic się nie dzieje.
                    simulatedUser.holdStill(activeRoutes, SetPreparation.DEFAULT_CALIBRATION_MILLIS + SIMULATED_HOLD_EXTRA_MS)
                    calibrationStartedAtMs = SystemClock.elapsedRealtime()
                    startSetModules(activeRoutes)
                }
                SetPreparation.Event.CalibrationRestarted -> {
                    // Ruch w trakcie kalibracji: moduły i zapis próbek serii zaczynają od nowa.
                    calibrationStartedAtMs = SystemClock.elapsedRealtime()
                    setSamplesFrom = recordedSamples.size
                    viewModelScope.launch { resetSetModules() }
                }
                SetPreparation.Event.CalibrationDone -> {
                    if (settings.preparationSounds) soundNotifier.playCalibrationDone()
                    calibrateMovementEngine()
                    beginMeasuredSet()
                }
            }
        }
        // Stan odświeża też pętla co PREPARATION_TICK_MS; tu tylko po zdarzeniu, żeby nie przebudowywać ekranu przy każdej próbce.
        if (events.isNotEmpty()) preparation?.let(::publishPreparation)
    }

    private fun publishPreparation(setPreparation: SetPreparation) {
        if (_uiState.value.phase != SessionPhase.PREPARING) return
        val snapshot = setPreparation.snapshot()
        _uiState.update {
            it.copy(
                preparation = PreparationUi(
                    stage = snapshot.stage,
                    countdownRemainingMs = snapshot.countdownRemainingMs,
                    calibrationProgress = snapshot.calibrationProgress,
                    restarts = snapshot.restarts,
                    waitingForData = snapshot.waitingForData,
                ),
            )
        }
    }

    /**
     * Koniec bezruchu przed serią: punkt odniesienia silnika faz (`calibrate()` z interfejsu Sławka).
     * Gdy się nie uda, moduł zgłasza [PhaseEngineStatus.UNAVAILABLE], a ekran pokazuje, że powtórzenia nie są liczone.
     */
    private fun calibrateMovementEngine() {
        viewModelScope.launch {
            try {
                if (moduleService.contains(moduleMovement)) {
                    moduleService.modifyModule(moduleMovement, PhaseMovementState::class) { (it as? PhaseMovementModule)?.calibrate() }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                // Moduł wyrejestrowany w międzyczasie (rezygnacja z serii) – nic do zrobienia.
            }
        }
    }

    /**
     * ZUPT z silnika Sławka: zerowanie prędkości, gdy silnik uzna bezruch (wejście w fazę REST).
     * Raz na wejście – dalej działa wykrywanie bezruchu w samym trackerze, które koryguje dryf żyroskopu
     * (ciągłe zerowanie by je blokowało).
     */
    private fun onMovementState(movement: PhaseMovementState, analyses: Set<MotionAnalysis>, settings: TrackingSettingsStep) {
        movementState = movement
        val enteredRest = movement.status == PhaseEngineStatus.ACTIVE &&
            movement.phase == MovementPhase.REST && lastMovementPhase != MovementPhase.REST
        lastMovementPhase = movement.phase
        if (enteredRest && MotionAnalysis.DYNAMICS in analyses) {
            viewModelScope.launch {
                try {
                    if (moduleService.contains(moduleVelocity)) {
                        moduleService.modifyModule(moduleVelocity, MotionState::class) { (it as? IMotionModule)?.zeroVelocityUpdate() }
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    // Moduł prędkości wyrejestrowany (koniec serii) – nic do zrobienia.
                }
            }
        }
        if (MotionAnalysis.REPS in analyses) {
            repsState = movement.reps
            _uiState.update { it.copy(live = it.live.copy(repCount = movement.reps.count, isMoving = movement.reps.isMoving)) }
        }
        if (MotionAnalysis.PAUSES in analyses) onPauseState(movement.pause, settings)
        if (_uiState.value.live.movementEngine != movement.status) {
            _uiState.update { it.copy(live = it.live.copy(movementEngine = movement.status)) }
        }
    }

    /** Koniec kalibracji: od teraz biegnie zegar serii, a ekran pokazuje podgląd na żywo. */
    private fun beginMeasuredSet() {
        val now = SystemClock.elapsedRealtime()
        calibrationOffsetMs = now - calibrationStartedAtMs
        setStartedAtMs = now
        setStartedAtEpochMs = Clock.System.now().toEpochMilliseconds()
        preparation = null
        preparationJob?.cancel()
        preparationJob = null
        _uiState.update { it.copy(phase = SessionPhase.IN_SET, preparation = null) }
    }

    /** Rezygnacja w trakcie przygotowania: sprzątanie modułów i próbek tej serii, powrót do poprzedniego ekranu. */
    private fun cancelPreparation() {
        if (_uiState.value.phase != SessionPhase.PREPARING) return
        preparationJob?.cancel()
        preparationJob = null
        preparation = null
        setJob?.cancel()
        setJob = null
        symmetryJob?.cancel()
        symmetryJob = null
        watchdog.finish()
        cleanupJob = viewModelScope.launch { deregisterModules() }
        if (recordedSamples.size > setSamplesFrom) recordedSamples.subList(setSamplesFrom, recordedSamples.size).clear()
        _uiState.update { it.copy(phase = phaseBeforePreparation, preparation = null, live = LiveSetUiState()) }
    }

    /** Reset modułów serii (po ruchu w trakcie kalibracji) – tylko tych, które są zarejestrowane. */
    private suspend fun resetSetModules() {
        for (id in allModules) {
            try {
                if (moduleService.contains(id)) moduleService.resetModule(id)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                // Moduł mógł zostać wyrejestrowany w międzyczasie – nic do zrobienia.
            }
        }
    }

    /**
     * Rejestracja modułów serii i zbieranie ich stanów – od początku kalibracji, żeby tracker prędkości skalibrował się
     * w tym samym bezruchu, a czasy powtórzeń, pauz i próbek miały wspólny początek.
     */
    private fun startSetModules(routes: Set<String>) {
        val state = _uiState.value
        val settings = state.settings
        // Parametry z szablonu (ustawienia zaawansowane) albo domyślne – stroją tracker prędkości.
        val advanced = settings.effectiveAdvanced
        val analyses = settings.requiredAnalyses
        val sides = state.sideAssignment?.takeIf { settings.symmetryTracking }

        setStartedAtMs = SystemClock.elapsedRealtime()
        setStartedAtEpochMs = Clock.System.now().toEpochMilliseconds()
        calibrationOffsetMs = 0L
        lastPauseCount = 0
        pauseAlertPlayed = false
        repsState = null
        movementState = null
        lastMovementPhase = MovementPhase.UNKNOWN
        dynamicsState = null
        pauseState = null
        sideState = null
        symmetryState = null
        symmetryPaused = false
        symmetryRepsBeforeRestart = emptyList()
        symmetryRepOffset = 0
        restoredUntilMs = 0L
        watchdog.watch(routes, lastConnectionStates)
        setSamplesFrom = recordedSamples.size

        val previousCleanup = cleanupJob
        setJob = viewModelScope.launch {
            previousCleanup?.join() // sprzątanie po poprzedniej serii musi się skończyć przed nową rejestracją

            // 1. Rejestracja modułów wynikających z szablonu (także niewidocznych, gdy wymaga ich inna metryka).
            //    Rejestracja pod tym samym identyfikatorem podmienia moduł na nowy, więc każda seria startuje od zera.
            // Powtórzenia i pauzy: silnik faz Sławka na jednym module (pomiarowym albo lewym przy symetrii).
            // Wczytanie modelu ONNX trwa chwilę – poza wątkiem głównym.
            val movementFlow = if (MotionAnalysis.REPS in analyses || MotionAnalysis.PAUSES in analyses) {
                val phaseDevice = state.measuringDeviceId?.takeIf { it in routes } ?: sides?.leftDeviceId ?: routes.firstOrNull()
                withContext(Dispatchers.Default) {
                    moduleService.registerModule({ phaseMovementModules.create(phaseDevice) }, routes, moduleMovement, PhaseMovementState::class)
                }
            } else null
            val dynamicsFlow = if (MotionAnalysis.DYNAMICS in analyses) {
                moduleService.registerModule({ DynamicsModule() }, routes, moduleDynamics, DynamicsState::class)
            } else null
            // Prędkość pionowa na żywo (wskaźnik). Wynik serii liczy się po jej końcu z surowych próbek – VelocityAnalysis.
            val velocityFlow = if (MotionAnalysis.DYNAMICS in analyses) {
                moduleService.registerModule({ VelocityMotionModule(advanced.velocityTrackerSettings()) }, routes, moduleVelocity, MotionState::class)
            } else null
            val sidesFlow = sides?.let { moduleService.registerModule({ SideDynamicsModule(it) }, routes, moduleSides, SideDynamicsState::class) }
            // Moduł symetrii żyje we własnym zadaniu – przy przerwie w połączeniu jest zatrzymywany i uruchamiany od nowa.
            sides?.let { startSymmetryModule(it, routes) }

            // 2. Zbieranie stanów modułów → UiState (i zapamiętanie do wyniku serii).
            movementFlow?.let { flow -> launch { flow.filterNotNull().collect { onMovementState(it, analyses, settings) } } }
            dynamicsFlow?.let { flow ->
                launch {
                    flow.filterNotNull().collect { dynamics ->
                        dynamicsState = dynamics
                        _uiState.update {
                            it.copy(live = it.live.copy(dynamics = dynamics.currentAcceleration, peakDynamics = dynamics.peakAcceleration))
                        }
                    }
                }
            }
            velocityFlow?.let { flow -> launch { flow.filterNotNull().collect { onMotionState(it) } } }
            sidesFlow?.let { flow ->
                launch {
                    flow.filterNotNull().collect { side ->
                        sideState = side
                        _uiState.update {
                            it.copy(
                                live = it.live.copy(
                                    leftAcceleration = side.left,
                                    rightAcceleration = side.right,
                                    peakLeft = side.peakLeft,
                                    peakRight = side.peakRight,
                                ),
                            )
                        }
                    }
                }
            }

            // 3. Surowe próbki serii (w pamięci) – po serii liczymy z nich prędkość i wykresy.
            launch { bleSensorManager.imuDataFlow.filter { it.deviceId in routes }.collect { recordedSamples += it } }

            // 4. Zegar serii (biegnie także w czasie przerwy w połączeniu) i ponawianie połączeń.
            launch {
                var lastConnectionRefreshMs = 0L
                while (isActive) {
                    val now = SystemClock.elapsedRealtime()
                    // Zegar serii rusza po kalibracji; połączenia pilnujemy od jej początku.
                    if (_uiState.value.phase == SessionPhase.IN_SET) {
                        _uiState.update { it.copy(live = it.live.copy(setElapsedMs = now - setStartedAtMs)) }
                    }
                    val restoredMessageExpired = restoredUntilMs != 0L && now >= restoredUntilMs
                    if (now - lastConnectionRefreshMs >= CONNECTION_TICK_MS || restoredMessageExpired) {
                        lastConnectionRefreshMs = now
                        if (restoredMessageExpired) restoredUntilMs = 0L
                        if (watchdog.tick() || restoredMessageExpired) refreshConnection()
                    }
                    delay(CLOCK_TICK_MS)
                }
            }
        }
    }

    /** Próg pauzy i dźwięk – logika prezentacji, więc należy do ViewModelu, nie do modułu analizy. */
    private fun onPauseState(pause: PauseState, settings: TrackingSettingsStep) {
        pauseState = pause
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

        setJob?.cancel()
        setJob = null
        symmetryJob?.cancel()
        symmetryJob = null
        cleanupJob = viewModelScope.launch { deregisterModules() }

        val record = buildSetRecord(state, watchdog.finish())
        // Próbki serii nie są już potrzebne – prędkość i wykresy są policzone.
        recordedSamples.clear()
        setSamplesFrom = 0
        result = result?.copy(sets = result?.sets.orEmpty() + record)
        val nextIndex = state.currentSetIndex + 1
        _uiState.update {
            it.copy(
                results = it.results + record,
                charts = charts,
                currentSetIndex = nextIndex,
                phase = SessionPhase.SET_SUMMARY,
                live = it.live.copy(connection = LiveConnectionUi()),
            )
        }
        persistProgress()
    }

    /** Składa wynik serii z ostatnich stanów modułów, nagranych próbek tej serii i przerw w połączeniu [gaps]. */
    private fun buildSetRecord(state: ExerciseSessionUiState, gaps: List<ConnectionGapRecord>): SetRecord {
        val settings = state.settings
        val analyses = settings.requiredAnalyses
        val plan = state.currentPlan ?: SetStep()
        val setSamples = recordedSamples.subList(setSamplesFrom, recordedSamples.size).toList()
        val sides = state.sideAssignment?.takeIf { settings.symmetryTracking }

        val reps = repsState
        val peak = listOfNotNull(dynamicsState?.peakAcceleration, sideState?.peakLeft, sideState?.peakRight).maxOrNull()
        // Prędkość liczona z surowych próbek serii (bez filtra wygładzającego, z czasem modułu – zgodnym z czasami powtórzeń).
        // Zerowanie prędkości w odcinkach bezruchu z silnika faz – jak na żywo (tylko gdy silnik działał).
        val restIntervals: List<RestInterval> = movementState?.takeIf { it.status == PhaseEngineStatus.ACTIVE }?.restIntervals.orEmpty()
        val velocitySeries = if (MotionAnalysis.DYNAMICS in analyses && setSamples.isNotEmpty()) {
            VelocityAnalysis.track(setSamples, settings.effectiveAdvanced.velocityTrackerSettings(), restIntervals)
        } else null
        // Wykresy serii (uproszczone punkty) idą do DATA, nie do wyniku – wynik zostaje mały.
        charts = charts.withSet(
            SetChartsBuilder.build(
                setNumber = state.currentSetNumber,
                samples = setSamples,
                velocity = velocitySeries,
                sides = sides,
                calibrationOffsetMs = calibrationOffsetMs,
                includeAcceleration = MotionAnalysis.DYNAMICS in analyses || sides != null,
            ),
        )
        val repRecords = reps?.reps.orEmpty().map { rep ->
            val repVelocity = velocitySeries?.let { VelocityAnalysis.repVelocity(it, rep.startOffsetMs, rep.endOffsetMs) }
            RepRecord(
                number = rep.number,
                startOffsetMs = rep.startOffsetMs,
                endOffsetMs = rep.endOffsetMs,
                peakAccelerationMs2 = rep.peakAcceleration,
                peakVelocityMs = repVelocity?.peakMs?.toFloat(),
                meanConcentricVelocityMs = repVelocity?.meanConcentricMs?.toFloat(),
            )
        }
        val repConcentric = repRecords.mapNotNull { it.meanConcentricVelocityMs }
        return SetRecord(
            setNumber = state.currentSetNumber,
            plannedReps = plan.reps,
            plannedWeightKg = plan.weightKg,
            detectedReps = if (MotionAnalysis.REPS in analyses) reps?.count ?: 0 else null,
            startedAtEpochMs = setStartedAtEpochMs,
            durationMs = SystemClock.elapsedRealtime() - setStartedAtMs,
            pauses = if (MotionAnalysis.PAUSES in analyses) pauseState?.pauses.orEmpty().map { PauseRecord(it.startOffsetMs, it.durationMs) } else null,
            peakAccelerationMs2 = if (MotionAnalysis.DYNAMICS in analyses) peak ?: 0f else null,
            reps = repRecords,
            symmetry = symmetryState?.let { symmetry ->
                SymmetryRecord(
                    algorithmVersion = symmetry.algorithmVersion,
                    isTestResult = symmetry.isTestResult,
                    reps = symmetry.reps.map { RepSymmetryRecord(it.repNumber, it.symmetryPercent, it.dominantSide) },
                )
            } ?: if (sides != null) SymmetryRecord(algorithmVersion = "brak", isTestResult = true, reps = emptyList()) else null,
            connectionGaps = gaps,
            peakVelocityMs = velocitySeries?.let { VelocityAnalysis.peak(it)?.toFloat() },
            meanConcentricVelocityMs = repConcentric.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            calibrationOffsetMs = calibrationOffsetMs,
        )
    }

    private fun correctSet(action: ExerciseSessionAction.CorrectSet) {
        val current = _uiState.value.results.firstOrNull { it.setNumber == action.setNumber } ?: return
        val reps = action.reps?.takeIf { it in 0..MAX_REPS }
        val weight = action.weightKg?.takeIf { it in 0.0..MAX_WEIGHT_KG }
        if ((action.reps != null && reps == null) || (action.weightKg != null && weight == null)) {
            _uiState.update { it.copy(message = "Popraw wartości: powtórzenia 0–$MAX_REPS, ciężar 0–${MAX_WEIGHT_KG.toInt()} kg.") }
            return
        }
        val updated = current.copy(correctedReps = reps, correctedWeightKg = weight)
        result = result?.withSet(updated)
        _uiState.update { state -> state.copy(results = state.results.map { if (it.setNumber == updated.setNumber) updated else it }) }
        persistProgress()
    }

    /** Przy pierwszej serii tworzymy rekord wykonania ćwiczenia (status IN_PROGRESS) i początek wyniku. */
    private fun ensureExerciseRecord(template: ExerciseTemplate, state: ExerciseSessionUiState) {
        if (exerciseCreationJob != null) return
        val createdAt = Clock.System.now()
        exerciseCreatedAt = createdAt
        val plan = state.plan ?: template.trainingPlan()
        val initial = ExerciseResult(
            template = TemplateSnapshot(templateId = template.id, name = template.name, settings = plan.settings, plannedSets = plan.sets),
            sideAssignment = state.sideAssignment?.takeIf { plan.settings.symmetryTracking },
            measuringDeviceId = state.measuringDeviceId,
            simulated = state.connectedDeviceIds.any(::isSimulatedDeviceId),
            startedAtEpochMs = createdAt.toEpochMilliseconds(),
        )
        result = initial
        exerciseCreationJob = viewModelScope.launch {
            try {
                val id = exerciseRepository.upsert(buildExercise(id = null, template = template, status = Exercise.Status.IN_PROGRESS, result = initial))
                exerciseId = id
                recentResults.put(id, initial)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                // Pomiar trwa dalej – nie przerywamy treningu z powodu bazy.
                _uiState.update { it.copy(message = "Trening nie zostanie zapisany (${error.message})") }
            }
        }
    }

    /** Zapis postępu po serii / korekcie (bez surowych próbek – te dopiero na końcu). */
    private fun persistProgress() {
        val snapshot = result ?: return
        val template = _uiState.value.template ?: return
        viewModelScope.launch {
            exerciseCreationJob?.join()
            val id = exerciseId ?: return@launch
            recentResults.put(id, snapshot)
            saveMutex.withLock {
                try {
                    exerciseRepository.upsert(
                        buildExercise(id = id, template = template, status = Exercise.Status.IN_PROGRESS, result = snapshot, data = chartsData()),
                    )
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    _uiState.update { it.copy(message = "Nie udało się zapisać postępu (${error.message})") }
                }
            }
        }
    }

    private fun finishExercise() {
        if (_uiState.value.isFinishing) return
        if (_uiState.value.phase == SessionPhase.PREPARING) cancelPreparation()
        if (_uiState.value.phase == SessionPhase.IN_SET) endSet()
        _uiState.update { it.copy(isFinishing = true, saveFailed = false) }

        viewModelScope.launch {
            cleanupJob?.join()
            exerciseCreationJob?.join()
            val state = _uiState.value
            val id = exerciseId
            val template = state.template
            val current = result
            if (id == null || template == null || current == null) {
                // Nie rozpoczęto żadnej serii albo rekordu nie udało się utworzyć – nie ma czego aktualizować.
                _uiState.update { it.copy(isFinishing = false, isClosed = true) }
                return@launch
            }
            val finished = current.copy(finishedAtEpochMs = Clock.System.now().toEpochMilliseconds())
            result = finished
            try {
                saveMutex.withLock {
                    exerciseRepository.upsert(
                        buildExercise(
                            id = id,
                            template = template,
                            status = if (finished.sets.isEmpty()) Exercise.Status.CANCELED else Exercise.Status.FINISHED,
                            result = finished,
                            data = chartsData(),
                        ),
                    )
                }
                recentResults.put(id, finished)
                _uiState.update {
                    if (finished.sets.isEmpty()) it.copy(isFinishing = false, isClosed = true) else it.copy(isFinishing = false, finishedExerciseId = id)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update { it.copy(isFinishing = false, saveFailed = true, message = "Nie udało się zapisać treningu (${error.message})") }
            }
        }
    }

    /** DATA ćwiczenia: same wykresy serii (bez surowych próbek). */
    private fun chartsData(): ExerciseData {
        val createdAt = exerciseCreatedAt ?: Clock.System.now()
        return ExerciseData(charts = charts, createdAt = createdAt, updatedAt = maxOf(createdAt, Clock.System.now()))
    }

    private fun buildExercise(
        id: String?,
        template: ExerciseTemplate,
        status: Exercise.Status,
        result: ExerciseResult,
        data: ExerciseData? = null,
    ): Exercise {
        val createdAt = exerciseCreatedAt ?: Clock.System.now()
        return Exercise(
            id = id,
            name = template.name,
            description = template.description,
            exerciseTemplate = template,
            data = data,
            result = result,
            status = status,
            createdAt = createdAt,
            updatedAt = maxOf(createdAt, Clock.System.now()),
        )
    }

    /** Wyrejestrowuje moduły tej sesji (tylko te, które są zarejestrowane). */
    private suspend fun deregisterModules() {
        for (id in allModules) {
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
        /** Odświeżanie odliczania i postępu kalibracji. */
        const val PREPARATION_TICK_MS = 100L
        /** Symulowany ćwiczący stoi trochę dłużej niż kalibracja – jak człowiek, który czeka na sygnał. */
        const val SIMULATED_HOLD_EXTRA_MS = 1_000L
        /** Co ile odświeżać odliczanie i ponawiać próby połączenia. */
        const val CONNECTION_TICK_MS = 1_000L
        /** Jak długo pokazywać „Połączenie przywrócone”. */
        const val RESTORED_MESSAGE_MS = 3_000L
        const val MAX_REPS = 999
        const val MAX_WEIGHT_KG = 999.0
    }
}
