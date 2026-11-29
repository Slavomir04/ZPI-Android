package com.example.zpi_android.ui.exercise.training

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.data.diagnostics.SetRecorder
import com.example.zpi_android.data.diagnostics.SetRecording
import com.example.zpi_android.data.diagnostics.SetRecordings
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseDataRepository
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.SetCharts
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.session.DeadLiftSession
import com.example.zpi_android.domain.exercise.session.DeadLiftSessionState
import com.example.zpi_android.domain.exercise.session.DeadLiftSetResult
import com.example.zpi_android.domain.exercise.session.toSetCharts
import com.example.zpi_android.domain.exercise.session.toSetRecord
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.modules.motion.impl.Bmi270MotionModule
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.BMI270HmmPhaseDetector
import com.example.zpi_android.ui.common.NavArgs
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Instant

enum class TrainingStage { LOADING, UNAVAILABLE, READY, COUNTDOWN, CALIBRATING, IN_SET, FINISHING_SET, SET_SUMMARY, SAVING, FINISHED }

/**
 * Recording of sets for diagnostics: whether it is on, whether the current set is recorded, the kept recordings
 * and the recording of the last set.
 */
data class TrainingDiagnostics(
    val recordSets: Boolean = false,
    val isRecording: Boolean = false,
    val files: List<File> = emptyList(),
    val filesSizeBytes: Long = 0,
    val lastRecording: SetRecording? = null,
)

data class TrainingUiState(
    val stage: TrainingStage = TrainingStage.LOADING,
    val templateName: String = "",
    val plan: TrainingPlan? = null,
    val unavailableReason: String? = null,
    val connectedDeviceIds: List<String> = emptyList(),
    val sessionDeviceIds: List<String> = emptyList(),
    /** Sides of the two modules chosen for symmetry; they stay while a set uses only one module. */
    val sides: SideAssignment? = null,
    val nextSetNumber: Int = 1,
    val recordedSets: List<SetRecord> = emptyList(),
    val lastSet: DeadLiftSetResult? = null,
    val lastRecord: SetRecord? = null,
    val lastCharts: SetCharts? = null,
    val countdownSeconds: Int? = null,
    val live: DeadLiftSessionState = DeadLiftSessionState(),
    val message: String? = null,
    val finishedExerciseId: String? = null,
    val diagnostics: TrainingDiagnostics = TrainingDiagnostics(),
) {
    val settings: TrackingSettingsStep get() = plan?.settings ?: TrackingSettingsStep()
    val plannedSetCount: Int get() = plan?.sets?.size ?: 0
    val nextPlannedSet: SetStep? get() = plan?.sets?.getOrNull(nextSetNumber - 1)
    val requiredModules: Int get() = settings.requiredActiveDevices
    val modulesForNextSet: List<String> get() = chooseModules(connectedDeviceIds, sessionDeviceIds, requiredModules)
    val canStartSet: Boolean get() = stage == TrainingStage.READY && connectedDeviceIds.isNotEmpty()

    /** True when the template measures symmetry, but the next set can use only one module. */
    val isSymmetryUnavailable: Boolean get() = settings.symmetryTracking && modulesForNextSet.size < requiredModules
    val disconnectedSessionDeviceIds: List<String> get() = sessionDeviceIds.filterNot { it in connectedDeviceIds }
    val isModuleDisconnected: Boolean get() = disconnectedSessionDeviceIds.isNotEmpty()
    val isPreparing: Boolean get() = stage == TrainingStage.COUNTDOWN || stage == TrainingStage.CALIBRATING
    private val isSetRunning: Boolean get() = isPreparing || stage == TrainingStage.IN_SET || stage == TrainingStage.FINISHING_SET

    val sidesForNextSet: SideAssignment? get() = sides?.takeIf { settings.symmetryTracking && it.names(modulesForNextSet) }

    /** Sides of the set in progress; null when it is measured without symmetry. */
    val setSides: SideAssignment? get() = sides?.takeIf { settings.symmetryTracking && it.names(sessionDeviceIds) }

    /** Sides follow the modules of the next set; during a set they stay as the set started. */
    fun withSidesForNextSet(): TrainingUiState =
        if (isSetRunning || !settings.symmetryTracking) this else copy(sides = sidesFor(modulesForNextSet, sides) ?: sides)
}

@HiltViewModel
class TrainingViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val templates: IExerciseTemplateRepository,
    private val exercises: IExerciseRepository,
    private val exerciseData: IExerciseDataRepository,
    private val sensors: IBleSensorManager,
    modules: IModuleService,
    @ApplicationContext context: Context,
    private val applicationScope: CoroutineScope,
    private val recordings: SetRecordings,
) : ViewModel() {

    private val templateId: String = requireNotNull(savedStateHandle[NavArgs.TEMPLATE_ID]) { "Brak id szablonu" }
    private val assets = context.assets
    private val session = DeadLiftSession(
        modules = modules,
        sensorData = sensors.imuDataFlow,
        createPhaseDetector = { BMI270HmmPhaseDetector.create(assets, DoubleArray(SENSOR_AXES)) },
        createMotionModule = { Bmi270MotionModule(MAX_VELOCITY_ERROR, CALIBRATION_WINDOW_SECONDS) },
    )

    private val _uiState = MutableStateFlow(TrainingUiState())
    val uiState: StateFlow<TrainingUiState> = _uiState.asStateFlow()

    private var template: ExerciseTemplate? = null
    private var exercise: Exercise? = null
    private var data: ExerciseData? = null
    private var preparation: Job? = null
    private var recorder: SetRecorder? = null

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch {
            val enabled = withContext(Dispatchers.IO) { recordings.isEnabled }
            _uiState.update { it.copy(diagnostics = it.diagnostics.copy(recordSets = enabled)) }
            refreshRecordings()
        }
        viewModelScope.launch {
            sensors.connectionStatesFlow.collect { states ->
                val connected = states.filterValues { it == DeviceConnectionState.DEVICE_STATE_CONNECTED }.keys.sorted()
                _uiState.update { it.copy(connectedDeviceIds = connected).withSidesForNextSet() }
            }
        }
        viewModelScope.launch { session.state.collect { live -> _uiState.update { it.copy(live = live) } } }
    }

    fun startSet() {
        val state = _uiState.value
        if (!state.canStartSet) return
        val deviceIds = state.modulesForNextSet
        val sides = state.sidesForNextSet
        preparation = viewModelScope.launch {
            try {
                if (state.sessionDeviceIds != deviceIds) {
                    if (state.sessionDeviceIds.isNotEmpty()) {
                        session.close()
                        _uiState.update { it.copy(sessionDeviceIds = emptyList()) }
                    }
                    withContext(Dispatchers.Default) {
                        // Module data is analysed off the main thread, so a busy screen cannot delay or drop it.
                        session.open(deviceIds, viewModelScope + Dispatchers.Default)
                        _uiState.update { it.copy(sessionDeviceIds = deviceIds) }
                    }
                }
                startRecording(state.nextSetNumber)
                for (seconds in state.settings.prepCountdownSeconds downTo 1) {
                    _uiState.update { it.copy(stage = TrainingStage.COUNTDOWN, countdownSeconds = seconds) }
                    delay(1_000)
                }
                _uiState.update { it.copy(stage = TrainingStage.CALIBRATING, countdownSeconds = null) }
                delay(CALIBRATION_HOLD_MS)
                if (session.startSet(sides)) {
                    _uiState.update { it.copy(stage = TrainingStage.IN_SET) }
                } else {
                    stopRecording(keep = false)
                    val modules = if (deviceIds.size > 1) "modułów" else "modułu"
                    showReady("Brak danych z $modules. Sprawdź połączenie i spróbuj ponownie.")
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                stopRecording(keep = false)
                showReady("Nie udało się rozpocząć serii (${error.message})")
            }
        }
    }

    fun cancelPreparation() {
        preparation?.cancel()
        preparation = null
        viewModelScope.launch { stopRecording(keep = false) }
        showReady(null)
    }

    fun finishSet() {
        if (_uiState.value.stage != TrainingStage.IN_SET) return
        _uiState.update { it.copy(stage = TrainingStage.FINISHING_SET) }
        viewModelScope.launch {
            val result = session.finishSet()
            val recording = stopRecording(keep = result != null)
            _uiState.update { it.copy(diagnostics = it.diagnostics.copy(lastRecording = recording)) }
            if (result == null) {
                showReady(null)
                return@launch
            }
            try {
                saveSet(result)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                showReady("Nie udało się zapisać serii (${error.message})")
            }
        }
    }

    fun discardSet() {
        if (_uiState.value.stage != TrainingStage.IN_SET) return
        _uiState.update { it.copy(stage = TrainingStage.FINISHING_SET) }
        viewModelScope.launch {
            session.finishSet()
            stopRecording(keep = true)
            showReady(null)
        }
    }

    fun setRecordSets(enabled: Boolean) {
        _uiState.update { it.copy(diagnostics = it.diagnostics.copy(recordSets = enabled)) }
        viewModelScope.launch(Dispatchers.IO) { recordings.isEnabled = enabled }
    }

    fun deleteRecordings() {
        if (recorder != null) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { recordings.deleteAll() }
            _uiState.update { it.copy(diagnostics = it.diagnostics.copy(lastRecording = null)) }
            refreshRecordings()
        }
    }

    /** Swaps the left and right module before the next set. */
    fun swapSides() {
        _uiState.update { state ->
            if (state.stage == TrainingStage.READY) state.copy(sides = state.sides?.swapped()) else state
        }
    }

    fun continueTraining() {
        if (_uiState.value.stage == TrainingStage.SET_SUMMARY) _uiState.update { it.copy(stage = TrainingStage.READY).withSidesForNextSet() }
    }

    fun correctLastSet(reps: Int?, weightKg: Double?) {
        val current = exercise ?: return
        val exerciseId = current.id ?: return
        val record = _uiState.value.lastRecord ?: return
        val corrected = record.withCorrection(reps, weightKg)
        val updated = current.withRecordedSet(corrected, nowMs())
        viewModelScope.launch {
            try {
                exercises.updateResult(exerciseId, updated.result)
                exercise = updated
                _uiState.update { it.copy(lastRecord = corrected, recordedSets = updated.result?.sets.orEmpty()) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update { it.copy(message = "Nie udało się zapisać korekty (${error.message})") }
            }
        }
    }

    fun finishTraining() {
        val current = exercise
        if (current == null) {
            _uiState.update { it.copy(stage = TrainingStage.FINISHED) }
            return
        }
        _uiState.update { it.copy(stage = TrainingStage.SAVING) }
        viewModelScope.launch {
            try {
                val finished = current.finished(nowMs())
                exercises.upsert(finished)
                exercise = finished
                _uiState.update { it.copy(stage = TrainingStage.FINISHED, finishedExerciseId = finished.id) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                showReady("Nie udało się zakończyć treningu (${error.message})")
            }
        }
    }

    fun reconnect() {
        for (deviceId in _uiState.value.disconnectedSessionDeviceIds) {
            try {
                sensors.connect(deviceId)
            } catch (error: RuntimeException) {
                _uiState.update { it.copy(message = "Nie udało się połączyć ponownie z modułem ${shortDeviceId(deviceId)} (${error.message})") }
            }
        }
    }

    fun dismissMessage() {
        _uiState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        val active = recorder
        session.recorder = null
        applicationScope.launch {
            session.close()
            active?.let { withContext(Dispatchers.IO) { it.close() } }
        }
    }

    private suspend fun load() {
        val loaded = try {
            templates.getById(templateId)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            null
        }
        when {
            loaded == null -> unavailable("Nie znaleziono szablonu ćwiczenia.")
            loaded.userId == null -> unavailable("To szablon udostępniony. Skopiuj go do swoich szablonów, aby rozpocząć trening.")
            else -> {
                template = loaded
                _uiState.update {
                    it.copy(stage = TrainingStage.READY, templateName = loaded.name, plan = loaded.trainingPlan()).withSidesForNextSet()
                }
            }
        }
    }

    private suspend fun saveSet(result: DeadLiftSetResult) {
        val state = _uiState.value
        val template = checkNotNull(template)
        val plan = checkNotNull(state.plan)
        val setNumber = state.nextSetNumber
        val now = nowMs()
        val record = result.toSetRecord(setNumber, plan.sets.getOrNull(setNumber - 1), plan.settings)
        val updated = (exercise ?: newTrainingExercise(template, plan, result.startedAtMs)).withRecordedSet(record, now, result.sides)
        val exerciseId = exercises.upsert(updated)
        exercise = updated.copy(id = exerciseId)
        val charts = result.toSetCharts(setNumber)
        _uiState.update {
            it.copy(
                stage = TrainingStage.SET_SUMMARY,
                nextSetNumber = setNumber + 1,
                recordedSets = updated.result?.sets.orEmpty(),
                lastSet = result,
                lastRecord = record,
                lastCharts = charts,
            )
        }
        val current = data ?: ExerciseData(
            id = UUID.randomUUID().toString(),
            exerciseId = exerciseId,
            createdAt = Instant.fromEpochMilliseconds(now),
        )
        val withCharts = current.copy(
            charts = current.charts.withSet(charts),
            updatedAt = maxOf(current.updatedAt, Instant.fromEpochMilliseconds(now)),
        )
        try {
            exerciseData.upsert(withCharts)
            data = withCharts
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            _uiState.update { it.copy(message = "Seria zapisana, ale bez wykresów (${error.message})") }
        }
    }

    /**
     * Records the set about to start when recording is on; the recording of the previous set is no longer shown.
     * Opening the file is quick, and done at once it cannot be lost when the preparation is cancelled.
     */
    private fun startRecording(setNumber: Int) {
        _uiState.update { it.copy(diagnostics = it.diagnostics.copy(lastRecording = null)) }
        if (!_uiState.value.diagnostics.recordSets || recorder != null) return
        try {
            val started = recordings.start(setNumber)
            recorder = started
            session.recorder = started
            _uiState.update { it.copy(diagnostics = it.diagnostics.copy(isRecording = true)) }
        } catch (error: Exception) {
            _uiState.update { it.copy(message = "Seria nie będzie nagrana (${error.message})") }
        }
    }

    /** Stops recording; [keep] false deletes the file, when no set took place. */
    private suspend fun stopRecording(keep: Boolean): SetRecording? {
        val active = recorder ?: return null
        recorder = null
        session.recorder = null
        _uiState.update { it.copy(diagnostics = it.diagnostics.copy(isRecording = false)) }
        val recording = withContext(Dispatchers.IO) { active.close().also { if (!keep) it.file.delete() } }
        refreshRecordings()
        return recording.takeIf { keep }
    }

    private suspend fun refreshRecordings() {
        val files = withContext(Dispatchers.IO) { recordings.files().map { it to it.length() } }
        _uiState.update {
            it.copy(diagnostics = it.diagnostics.copy(files = files.map { (file, _) -> file }, filesSizeBytes = files.sumOf { (_, size) -> size }))
        }
    }

    private fun showReady(message: String?) {
        _uiState.update {
            it.copy(stage = TrainingStage.READY, countdownSeconds = null, message = message ?: it.message).withSidesForNextSet()
        }
    }

    private fun unavailable(reason: String) {
        _uiState.update { it.copy(stage = TrainingStage.UNAVAILABLE, unavailableReason = reason) }
    }

    private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

    private companion object {
        const val SENSOR_AXES = 6
        const val CALIBRATION_HOLD_MS = 1_500L
        const val CALIBRATION_WINDOW_SECONDS = 0.5
        const val MAX_VELOCITY_ERROR = 1.0
    }
}
