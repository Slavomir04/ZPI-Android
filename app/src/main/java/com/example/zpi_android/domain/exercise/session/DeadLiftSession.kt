package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.modules.motion.IMotionModule
import com.example.zpi_android.domain.module.modules.motion.MotionState
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import com.example.zpi_android.domain.module.modules.phase.RestPosition
import com.example.zpi_android.domain.module.modules.tilt.BarbellCenterTiltState
import com.example.zpi_android.domain.module.modules.tilt.IBarbelTiltCenter
import com.example.zpi_android.domain.module.modules.tilt.ImuAxis
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorConfiguration
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.time.Clock

/**
 * Deadlift training with one or two measuring modules: registers a phase detector, a motion module and a tilt module
 * for every measuring module in [IModuleService], combines their states into repetitions, pauses on the floor, barbell
 * velocity and tilt, and calibrates every motion module again while the barbell rests, which levels it and zeroes its
 * velocity.
 *
 * One module leads every set: the one that sent clearly more data just before the set started. Repetitions, pauses
 * and velocities follow it alone, also through short breaks in its data, because the phases of the other module may
 * come late and taking them over moved the set back in time. Only when the leader sends nothing for [LEADER_LOSS_MS]
 * does a module still sending data take over, from its next phase change.
 * The tilt of the barbell at every module, see [tiltConfigurationOf], gives the experimental symmetry of every pull
 * from the leading module alone.
 * While a module shows the barbell standing still on the floor or held up, its phase detector is told so, see
 * [DeadLiftSetTracker.restingAt].
 * Raw [sensorData] shows whether each module still sends data; after a break its modules start again.
 * Create one per training and call [close] when it ends.
 */
class DeadLiftSession(
    private val modules: IModuleService,
    private val sensorData: Flow<ImuData>,
    private val createPhaseDetector: () -> IPhaseDetectorModule,
    private val createMotionModule: () -> IMotionModule,
    private val createTiltModule: (TiltSensorConfiguration) -> IBarbelTiltCenter,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val finishDelayMs: Long = PHASE_DECISION_DELAY_MS,
    private val watchdogPeriodMs: Long = WATCHDOG_PERIOD_MS,
) {
    private data class CalibrationSample(val data: ImuData, val receivedAtMs: Long)

    private data class Registration(
        val channel: Channel,
        val phases: StateFlow<PhaseDetectorState?>,
        val motions: StateFlow<MotionState?>,
        val tilts: StateFlow<BarbellCenterTiltState?>,
    )

    private class Channel(
        val deviceId: String,
        val phaseModuleId: String,
        val motionModuleId: String,
        val tiltModuleId: String,
        val phaseDetector: IPhaseDetectorModule,
        val motion: IMotionModule,
        val tilt: IBarbelTiltCenter,
        var lastDataAtMs: Long,
    ) {
        var lastPhase: PhaseDetectorState? = null
        var lastMotion = MotionState()
        var dataMissing = false
        var calibrationPending = false
        var calibratedAtMs: Long? = null
        var phaseCalibrated = false
        val calibrationSamples = ArrayDeque<CalibrationSample>()
        var restingAt: RestPosition? = null
        private val recentDataAtMs = ArrayDeque<Long>()

        fun discardOldCalibrationSamples(nowMs: Long) {
            while (calibrationSamples.firstOrNull()?.let { nowMs - it.receivedAtMs > CALIBRATION_WINDOW_MS } == true) {
                calibrationSamples.removeFirst()
            }
        }

        fun addData(receivedAtMs: Long) {
            recentDataAtMs.addLast(receivedAtMs)
            recentDataCount(receivedAtMs)
        }

        /** Samples received in the last [LEADER_DATA_WINDOW_MS]. */
        fun recentDataCount(nowMs: Long): Int {
            while (recentDataAtMs.isNotEmpty() && recentDataAtMs.first() <= nowMs - LEADER_DATA_WINDOW_MS) {
                recentDataAtMs.removeFirst()
            }
            return recentDataAtMs.size
        }
    }

    private val sessionId = UUID.randomUUID().toString()
    private val mutex = Mutex()
    private var channels: List<Channel> = emptyList()
    private var phaseSource: Channel? = null
    private var collector: Job? = null
    private var tracker: DeadLiftSetTracker? = null

    private val _state = MutableStateFlow(DeadLiftSessionState())
    val state: StateFlow<DeadLiftSessionState> = _state.asStateFlow()

    fun phaseModuleIdOf(deviceId: String): String = "$MODULE_ID_PREFIX/$sessionId/$deviceId/phase"

    fun motionModuleIdOf(deviceId: String): String = "$MODULE_ID_PREFIX/$sessionId/$deviceId/motion"

    fun tiltModuleIdOf(deviceId: String): String = "$MODULE_ID_PREFIX/$sessionId/$deviceId/tilt"

    /** Starts analysing data of the module [deviceId] in [scope]. */
    suspend fun open(deviceId: String, scope: CoroutineScope) = open(listOf(deviceId), scope)

    /**
     * Starts analysing data of one or two modules in [scope]; the first one leads until a set chooses its leader.
     * @throws IllegalArgumentException without one or two different modules
     * @throws IllegalStateException if the session is already open
     */
    suspend fun open(deviceIds: List<String>, scope: CoroutineScope) {
        require(deviceIds.size in 1..DeadLiftSetTracker.MAX_DEVICES && deviceIds.distinct().size == deviceIds.size) {
            "One or two different modules required"
        }
        check(collector == null) { "Session is already open" }
        val registered = mutableListOf<String>()
        val opened = try {
            deviceIds.map { deviceId ->
                val channel = Channel(
                    deviceId = deviceId,
                    phaseModuleId = phaseModuleIdOf(deviceId),
                    motionModuleId = motionModuleIdOf(deviceId),
                    tiltModuleId = tiltModuleIdOf(deviceId),
                    phaseDetector = createPhaseDetector(),
                    motion = createMotionModule(),
                    tilt = createTiltModule(tiltConfigurationOf(deviceId)),
                    lastDataAtMs = clock(),
                )
                val phases = modules.registerModule(
                    { channel.phaseDetector }, setOf(deviceId), channel.phaseModuleId, PhaseDetectorState::class,
                ).also { registered += channel.phaseModuleId }
                val motions = modules.registerModule(
                    { channel.motion }, setOf(deviceId), channel.motionModuleId, MotionState::class,
                ).also { registered += channel.motionModuleId }
                val tilts = modules.registerModule(
                    { channel.tilt }, setOf(deviceId), channel.tiltModuleId, BarbellCenterTiltState::class,
                ).also { registered += channel.tiltModuleId }
                Registration(channel, phases, motions, tilts)
            }
        } catch (error: Exception) {
            registered.forEach { modules.deregisterModule(it) }
            throw error
        }
        channels = opened.map { it.channel }
        phaseSource = channels.first()
        val byDevice = channels.associateBy { it.deviceId }
        collector = scope.launch {
            for ((channel, phases, motions, tilts) in opened) {
                launch { phases.filterNotNull().collect { mutex.withLock { onPhase(channel, it) } } }
                launch { motions.filterNotNull().collect { mutex.withLock { onMotion(channel, it, clock()) } } }
                launch { tilts.filterNotNull().collect { mutex.withLock { onTilt(channel, it.center, clock()) } } }
            }
            launch {
                sensorData.collect { data ->
                    byDevice[data.deviceId]?.let { channel -> mutex.withLock { onData(channel, data, clock()) } }
                }
            }
            launch {
                while (true) {
                    delay(watchdogPeriodMs)
                    checkData()
                }
            }
        }
    }

    /**
     * Calibrates the modules with the barbell resting on the floor and starts a new set led by one of the calibrated
     * modules, see [chooseLeader]. A module that cannot be calibrated yet is calibrated on its next data, but
     * measured and its live velocity trusted only from its next still stop.
     * @param sides sides of the two modules, for acceleration curves of both ends; null without them
     * @return false when no module has data to calibrate on yet
     * @throws IllegalStateException if the session is not open
     * @throws IllegalArgumentException if [sides] do not name the modules of the session
     */
    suspend fun startSet(sides: SideAssignment? = null): Boolean = mutex.withLock {
        check(channels.isNotEmpty()) { "Session is not open" }
        require(sides == null || setOf(sides.leftDeviceId, sides.rightDeviceId) == channels.map { it.deviceId }.toSet()) {
            "Sides must name the modules of the session"
        }
        val calibrationAtMs = clock()
        val calibrated = channels.filter { calibrate(it, calibrationAtMs, phaseDetectorToo = true) }
        if (calibrated.isEmpty()) return@withLock false
        val leader = chooseLeader(calibrated)
        switchPhaseSource(leader)
        val tracker = DeadLiftSetTracker(clock(), channels.map { it.deviceId }, sides, leader.deviceId)
        for (channel in calibrated) {
            channel.calibrationPending = false
            channel.calibratedAtMs = tracker.startedAtMs
        }
        for (channel in channels - calibrated.toSet()) {
            channel.calibrationPending = true
            channel.calibratedAtMs = null
            channel.phaseCalibrated = false
            tracker.beginUnmeasured(tracker.startedAtMs, channel.deviceId)
        }
        this.tracker = tracker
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
            channels.forEach { tellRestingAt(it, null) }
            publish()
            result
        }
    }

    /**
     * Marks the data of a module as missing when it has sent nothing for [DeadLiftSetTracker.DATA_GAP_MS] and
     * replaces a leader silent for [LEADER_LOSS_MS].
     */
    internal suspend fun checkData() = mutex.withLock {
        val nowMs = clock()
        val silent = channels.filter { !it.dataMissing && nowMs - it.lastDataAtMs > DeadLiftSetTracker.DATA_GAP_MS }
        silent.forEach { it.dataMissing = true }
        val replaced = replaceLostLeader(nowMs)
        if (silent.isNotEmpty() || replaced) publish()
    }

    /** Stops analysis and removes the modules from [IModuleService]. */
    suspend fun close() {
        collector?.cancelAndJoin()
        collector = null
        mutex.withLock {
            for (channel in channels) {
                modules.deregisterModule(channel.phaseModuleId)
                modules.deregisterModule(channel.motionModuleId)
                modules.deregisterModule(channel.tiltModuleId)
            }
            channels = emptyList()
            phaseSource = null
            tracker = null
            _state.value = DeadLiftSessionState()
        }
    }

    private fun onPhase(channel: Channel, state: PhaseDetectorState) {
        channel.lastPhase = state
        if (channel === phaseSource) tracker?.onPhase(state.phase, state.timestamp)
        publish()
    }

    private suspend fun onData(channel: Channel, data: ImuData, receivedAtMs: Long) {
        val previousAtMs = channel.lastDataAtMs
        channel.lastDataAtMs = receivedAtMs
        channel.addData(receivedAtMs)
        if (channel.dataMissing || receivedAtMs - previousAtMs > DeadLiftSetTracker.DATA_GAP_MS) {
            channel.dataMissing = false
            restartModulesAfterDataGap(channel, previousAtMs)
            publish()
        }
        channel.discardOldCalibrationSamples(receivedAtMs)
        if (data.controllerTimestampUs >= 0) {
            channel.calibrationSamples.addLast(CalibrationSample(data, receivedAtMs))
        }
        if (channel.calibrationPending && calibrate(channel, receivedAtMs, phaseDetectorToo = !channel.phaseCalibrated)) {
            channel.calibrationPending = false
        }
    }

    /** Received like motion states, so the tilt and the velocity of a module share one time base in the tracker. */
    private fun onTilt(channel: Channel, tilt: TiltSensorState, receivedAtMs: Long) {
        val degrees = tilt.rawTiltDegrees ?: return
        tracker?.onTilt(receivedAtMs, degrees, channel.deviceId)
    }

    private suspend fun onMotion(channel: Channel, state: MotionState, receivedAtMs: Long) {
        channel.lastMotion = state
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
                channel.deviceId,
            )
            if (tracker.takeRestCalibration(channel.deviceId)) {
                if (!calibrate(channel, receivedAtMs, phaseDetectorToo = false)) {
                    modules.modifyModule(channel.motionModuleId, MotionState::class) { channel.motion.zeroVelocityUpdate() }
                }
                channel.calibratedAtMs = receivedAtMs
            }
            tellRestingAt(channel, tracker.restingAt(channel.deviceId))
        }
        publish()
    }

    private suspend fun tellRestingAt(channel: Channel, position: RestPosition?) {
        if (position == channel.restingAt) return
        channel.restingAt = position
        modules.modifyModule(channel.phaseModuleId, PhaseDetectorState::class) { channel.phaseDetector.setRestingAt(position) }
    }

    /** @return false when the module has no data to calibrate on yet */
    private suspend fun calibrate(channel: Channel, nowMs: Long, phaseDetectorToo: Boolean): Boolean {
        channel.discardOldCalibrationSamples(nowMs)
        val samples = channel.calibrationSamples.map { it.data }
        if (samples.isEmpty()) return false

        return try {
            modules.modifyModule(channel.motionModuleId, MotionState::class) {
                channel.motion.calibrate(samples)
                check(channel.motion.getState().estimationStatus == MotionStatus.TRACKING)
            }
            if (phaseDetectorToo) {
                modules.modifyModule(channel.phaseModuleId, PhaseDetectorState::class) {
                    channel.phaseDetector.calibrate(samples)
                }
                channel.phaseCalibrated = true
            }
            true
        } catch (error: IllegalStateException) {
            false
        }
    }

    /**
     * After a break the modules would interpolate and integrate over the missing time, and after a module
     * restart its clock starts from zero, so they are reset. The tilt module starts from the accelerometer again but
     * keeps its gyroscope offset. The motion module is calibrated on the first data again, possibly in motion, so its
     * movements are measured and its live velocity trusted only after it is levelled at the next still stop.
     */
    private suspend fun restartModulesAfterDataGap(channel: Channel, lastDataAtMs: Long) {
        modules.resetModule(channel.phaseModuleId)
        modules.resetModule(channel.motionModuleId)
        modules.modifyModule(channel.tiltModuleId, BarbellCenterTiltState::class) { channel.tilt.resetReadings() }
        channel.calibrationSamples.clear()
        channel.lastMotion = MotionState()
        channel.calibrationPending = true
        channel.calibratedAtMs = null
        tracker?.beginUnmeasured(lastDataAtMs, channel.deviceId)
    }

    /**
     * The module that sent the most data in the last [LEADER_DATA_WINDOW_MS] leads the set. The current leader keeps
     * leading unless another module sent [LEADER_CHANGE_RATIO] times as much, so modules sending equally well do not
     * swap from set to set.
     */
    private fun chooseLeader(candidates: List<Channel>): Channel {
        val nowMs = clock()
        val best = candidates.maxBy { it.recentDataCount(nowMs) }
        val current = phaseSource?.takeIf { it in candidates } ?: return best
        return if (best.recentDataCount(nowMs) > current.recentDataCount(nowMs) * LEADER_CHANGE_RATIO) best else current
    }

    /**
     * A leader that has sent nothing for [LEADER_LOSS_MS] is replaced by a module still sending data. The set
     * continues from the next phase change of the new leader, since its current phase may be late; its values count
     * from the last data of the previous leader.
     * @return true when the leader was replaced
     */
    private fun replaceLostLeader(nowMs: Long): Boolean {
        val leader = phaseSource ?: return false
        if (nowMs - leader.lastDataAtMs <= LEADER_LOSS_MS) return false
        val replacement = channels.firstOrNull { it !== leader && !it.dataMissing } ?: return false
        switchPhaseSource(replacement)
        tracker?.changeLeader(replacement.deviceId, leader.lastDataAtMs)
        return true
    }

    private fun switchPhaseSource(channel: Channel) {
        if (channel === phaseSource) return
        phaseSource = channel
    }

    private fun publish() {
        val set = tracker?.snapshot()
        val sending = channels.filter { !it.dataMissing }
        val nowMs = clock()
        val velocitySource = phaseSource?.takeIf { !it.dataMissing } ?: sending.firstOrNull() ?: phaseSource
        _state.value = DeadLiftSessionState(
            setStartedAtMs = tracker?.startedAtMs,
            phase = phaseSource?.lastPhase?.phase ?: MovementPhase.UNKNOWN,
            repetitions = set?.repetitions.orEmpty(),
            bottomPauses = set?.bottomPauses.orEmpty(),
            currentBottomPauseStartOffsetMs = set?.currentBottomPauseStartOffsetMs,
            velocityMetersPerSecond = when {
                tracker?.isStillAtRest == true -> 0.0
                velocitySource == null -> 0.0
                else -> velocitySource.liveVelocity()
            },
            isMotionReliable = velocitySource != null && !velocitySource.dataMissing &&
                velocitySource.isLiveVelocityTrusted(nowMs),
            tiltDegrees = velocitySource?.let { tracker?.liveTilt(it.deviceId) },
            dataMissingSinceMs = channels.takeIf { it.isNotEmpty() && sending.isEmpty() }?.maxOf { it.lastDataAtMs },
            missingDeviceIds = channels.filter { it.dataMissing }.map { it.deviceId }.toSet(),
        )
    }

    /** Velocity of the module without its error measured at the last still stop. */
    private fun Channel.liveVelocity(): Double = lastMotion.velY - (tracker?.zeroPoint(deviceId)?.velocity ?: 0.0)

    /**
     * The motion module marks its velocity unreliable from a worst-case error of the sensor taken from its datasheet,
     * which passes 1 m/s within 2–3 s of calibration, in the middle of a repetition. Drift is removed per movement
     * anyway, so the live velocity of a module is trusted while the module was levelled after its last break in data
     * and its velocity error, subtracted from the live velocity, was measured at a recent still stop.
     */
    private fun Channel.isLiveVelocityTrusted(nowMs: Long): Boolean {
        val calibrated = calibratedAtMs ?: return false
        if (calibrationPending) return false
        val measuredAtMs = maxOf(calibrated, tracker?.zeroPoint(deviceId)?.atMs ?: calibrated)
        return nowMs - measuredAtMs <= LIVE_VELOCITY_TRUST_MS
    }

    companion object {
        const val MODULE_ID_PREFIX = "deadlift-session"
        internal const val CALIBRATION_WINDOW_MS = 500L

        /** Without a still stop for longer than this the live velocity may have drifted noticeably. */
        const val LIVE_VELOCITY_TRUST_MS = 10_000L

        /** Data received in this time before a set shows which module sends it best. */
        const val LEADER_DATA_WINDOW_MS = 2_000L
        const val LEADER_CHANGE_RATIO = 1.2

        /** Short breaks in the data of the leader are waited out; after this long it is lost. */
        const val LEADER_LOSS_MS = 3_000L

        /** Fixed lag of the HMM phase detector (7 samples at 10 Hz) with a margin. */
        const val PHASE_DECISION_DELAY_MS = 1_000L
        const val WATCHDOG_PERIOD_MS = 250L

        /**
         * A module mounted as the mounting guide shows has its Z axis along the barbell, pointing to the left end, so
         * the right end is higher when that axis points down; the tilt is positive then.
         */
        fun tiltConfigurationOf(deviceId: String) = TiltSensorConfiguration(deviceId, ImuAxis.Z, invertDirection = true)
    }
}
