package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.modules.motion.IMotionModule
import com.example.zpi_android.domain.module.modules.motion.MotionState
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.time.Clock

/**
 * Deadlift training with one measuring module: registers a phase detector and a motion module in
 * [IModuleService], combines their states into repetitions, pauses on the floor and barbell velocity,
 * and calibrates the motion module again while the barbell rests, which levels it and zeroes its velocity.
 * Raw [sensorData] shows whether the module still sends data; after a break both modules start again.
 * Create one per training and call [close] when it ends.
 */
class DeadLiftSession(
    private val modules: IModuleService,
    private val sensorData: Flow<ImuData>,
    private val createPhaseDetector: () -> IPhaseDetectorModule,
    private val createMotionModule: () -> IMotionModule,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val finishDelayMs: Long = PHASE_DECISION_DELAY_MS,
    private val watchdogPeriodMs: Long = WATCHDOG_PERIOD_MS,
) {
    private val sessionId = UUID.randomUUID().toString()
    val phaseModuleId = "$MODULE_ID_PREFIX/$sessionId/phase"
    val motionModuleId = "$MODULE_ID_PREFIX/$sessionId/motion"
    private val mutex = Mutex()
    private var phaseDetector: IPhaseDetectorModule? = null
    private var motionModule: IMotionModule? = null
    private var collector: Job? = null
    private var tracker: DeadLiftSetTracker? = null
    private var lastPhase = MovementPhase.UNKNOWN
    private var lastMotion = MotionState()
    private var lastDataAtMs: Long? = null
    private var dataMissing = false
    private var calibrationPending = false
    private var calibratedAtMs: Long? = null

    private val _state = MutableStateFlow(DeadLiftSessionState())
    val state: StateFlow<DeadLiftSessionState> = _state.asStateFlow()

    /**
     * Starts analysing data of the module [deviceId] in [scope].
     * @throws IllegalStateException if the session is already open
     */
    suspend fun open(deviceId: String, scope: CoroutineScope) {
        check(collector == null) { "Session is already open" }
        val detector = createPhaseDetector()
        val motion = createMotionModule()
        val phases = modules.registerModule({ detector }, setOf(deviceId), phaseModuleId, PhaseDetectorState::class)
        val motions = try {
            modules.registerModule({ motion }, setOf(deviceId), motionModuleId, MotionState::class)
        } catch (error: Exception) {
            modules.deregisterModule(phaseModuleId)
            throw error
        }
        phaseDetector = detector
        motionModule = motion
        lastDataAtMs = clock()
        collector = scope.launch {
            launch { phases.filterNotNull().collect { mutex.withLock { onPhase(it) } } }
            launch { motions.filterNotNull().collect { mutex.withLock { onMotion(it, clock()) } } }
            launch { sensorData.filter { it.deviceId == deviceId }.collect { mutex.withLock { onData(clock()) } } }
            launch {
                while (true) {
                    delay(watchdogPeriodMs)
                    checkData()
                }
            }
        }
    }

    /**
     * Calibrates both modules with the barbell resting on the floor and starts a new set.
     * @return false when the modules have no data to calibrate on yet
     * @throws IllegalStateException if the session is not open
     */
    suspend fun startSet(): Boolean = mutex.withLock {
        val detector = checkNotNull(phaseDetector) { "Session is not open" }
        val motion = checkNotNull(motionModule) { "Session is not open" }
        try {
            modules.modifyModule(motionModuleId, MotionState::class) { motion.calibrate() }
            modules.modifyModule(phaseModuleId, PhaseDetectorState::class) { detector.calibrate() }
        } catch (error: IllegalStateException) {
            return@withLock false
        }
        calibratedAtMs = clock()
        tracker = DeadLiftSetTracker(clock())
        publish()
        true
    }

    /**
     * Ends the set after waiting for the delayed phase decisions about its last movement.
     * @return results of the set, or null when no set was in progress
     */
    suspend fun finishSet(): DeadLiftSetResult? {
        if (finishDelayMs > 0) delay(finishDelayMs)
        return mutex.withLock {
            val result = tracker?.finish(clock())
            tracker = null
            publish()
            result
        }
    }

    /** Marks the data as missing when the module has sent nothing for [DeadLiftSetTracker.DATA_GAP_MS]. */
    internal suspend fun checkData() = mutex.withLock {
        val last = lastDataAtMs ?: return@withLock
        if (!dataMissing && clock() - last > DeadLiftSetTracker.DATA_GAP_MS) {
            dataMissing = true
            publish()
        }
    }

    /** Stops analysis and removes the modules from [IModuleService]. */
    suspend fun close() {
        collector?.cancelAndJoin()
        collector = null
        mutex.withLock {
            if (phaseDetector != null) modules.deregisterModule(phaseModuleId)
            if (motionModule != null) modules.deregisterModule(motionModuleId)
            phaseDetector = null
            motionModule = null
            tracker = null
            _state.value = DeadLiftSessionState()
        }
    }

    private fun onPhase(state: PhaseDetectorState) {
        lastPhase = state.phase
        tracker?.onPhase(state.phase, state.timestamp)
        publish()
    }

    private suspend fun onData(receivedAtMs: Long) {
        val previousAtMs = lastDataAtMs ?: receivedAtMs
        lastDataAtMs = receivedAtMs
        if (dataMissing || receivedAtMs - previousAtMs > DeadLiftSetTracker.DATA_GAP_MS) {
            dataMissing = false
            restartModulesAfterDataGap(previousAtMs)
            publish()
        }
        if (calibrationPending) {
            val motion = checkNotNull(motionModule)
            try {
                modules.modifyModule(motionModuleId, MotionState::class) { motion.calibrate() }
                calibrationPending = false
            } catch (error: IllegalStateException) {
                return
            }
        }
    }

    private suspend fun onMotion(state: MotionState, receivedAtMs: Long) {
        lastMotion = state
        val tracker = tracker
        if (tracker != null) {
            tracker.onMotion(
                MotionSample(
                    timeMs = receivedAtMs,
                    velocity = state.velY,
                    accelerationX = state.accX,
                    accelerationY = state.accY,
                    accelerationZ = state.accZ,
                ),
            )
            if (tracker.takeRestCalibration()) {
                val motion = checkNotNull(motionModule)
                try {
                    modules.modifyModule(motionModuleId, MotionState::class) { motion.calibrate() }
                } catch (error: IllegalStateException) {
                    modules.modifyModule(motionModuleId, MotionState::class) { motion.zeroVelocityUpdate() }
                }
                calibratedAtMs = receivedAtMs
            }
        }
        publish()
    }

    /**
     * After a break the modules would interpolate and integrate over the missing time, and after a module
     * restart its clock starts from zero, so both are reset. The motion module is calibrated on the first data
     * again, possibly in motion, so its movements are measured and its live velocity trusted only after it is
     * levelled at the next still stop.
     */
    private suspend fun restartModulesAfterDataGap(lastDataAtMs: Long) {
        modules.resetModule(phaseModuleId)
        modules.resetModule(motionModuleId)
        lastMotion = MotionState()
        calibrationPending = true
        calibratedAtMs = null
        tracker?.beginUnmeasured(lastDataAtMs)
    }

    private fun publish() {
        val set = tracker?.snapshot()
        _state.value = DeadLiftSessionState(
            setStartedAtMs = tracker?.startedAtMs,
            phase = lastPhase,
            repetitions = set?.repetitions.orEmpty(),
            bottomPauses = set?.bottomPauses.orEmpty(),
            currentBottomPauseStartOffsetMs = set?.currentBottomPauseStartOffsetMs,
            velocityMetersPerSecond = if (tracker?.isStillAtRest == true) 0.0 else lastMotion.velY,
            isMotionReliable = isLiveVelocityTrusted(),
            dataMissingSinceMs = lastDataAtMs.takeIf { dataMissing },
        )
    }

    /**
     * The motion module marks its velocity unreliable from a worst-case error of the sensor taken from its datasheet,
     * which passes 1 m/s within 2–3 s of calibration, in the middle of a repetition. Drift is removed
     * per movement anyway, so the live velocity is trusted while the module was calibrated at a recent stop.
     */
    private fun isLiveVelocityTrusted(): Boolean {
        val calibrated = calibratedAtMs ?: return false
        return !dataMissing && !calibrationPending && clock() - calibrated <= LIVE_VELOCITY_TRUST_MS
    }

    companion object {
        const val MODULE_ID_PREFIX = "deadlift-session"

        /** Without a stop for longer than this the live velocity may have drifted noticeably. */
        const val LIVE_VELOCITY_TRUST_MS = 10_000L

        /** Fixed lag of the HMM phase detector (7 samples at 10 Hz) with a margin. */
        const val PHASE_DECISION_DELAY_MS = 1_000L
        const val WATCHDOG_PERIOD_MS = 250L
    }
}
