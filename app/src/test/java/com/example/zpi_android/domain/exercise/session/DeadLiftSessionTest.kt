package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.module.IModule
import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.modules.motion.IMotionModule
import com.example.zpi_android.domain.module.modules.motion.MotionState
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import com.example.zpi_android.domain.module.modules.phase.RestPosition
import com.example.zpi_android.domain.module.modules.tilt.IBarbelTiltCenter
import com.example.zpi_android.domain.module.modules.tilt.impl.BarbellCenterTiltModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlin.math.cos
import kotlin.math.sin
import kotlin.reflect.KClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadLiftSessionTest {
    private val service = FakeModuleService()
    private val detector = FakePhaseDetector()
    private val motion = FakeMotionModule()
    private var nowMs = 100_000L

    /** Tilt of the barbell in the samples of the modules, positive when the right end is higher. */
    private var rightEndUpDegrees = 0.0
    private val sensorData = MutableSharedFlow<ImuData>(extraBufferCapacity = 64)
    private val session = DeadLiftSession(
        modules = service,
        sensorData = sensorData,
        createPhaseDetector = { detector },
        createMotionModule = { motion },
        createTiltModule = { BarbellCenterTiltModule(it) },
        clock = { nowMs },
        finishDelayMs = 0,
        watchdogPeriodMs = 3_600_000,
    )
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())

    @Test
    fun registersItsModulesOnTheChosenDevice() = runBlocking {
        session.open("sensor-1", scope)

        assertEquals(setOf("sensor-1"), service.routes[session.phaseModuleIdOf("sensor-1")])
        assertEquals(setOf("sensor-1"), service.routes[session.motionModuleIdOf("sensor-1")])
        assertEquals(setOf("sensor-1"), service.routes[session.tiltModuleIdOf("sensor-1")])
        assertThrows(IllegalStateException::class.java) { runBlocking { session.open("sensor-1", scope) } }
        close()
    }

    @Test
    fun startsASetOnlyAfterBothModulesAreCalibrated() = runBlocking {
        session.open("sensor-1", scope)
        assertEquals(false, session.startSet())
        sensorSample()
        motion.failCalibration = true
        assertEquals(false, session.startSet())
        assertTrue(!session.state.value.isSetInProgress)

        motion.failCalibration = false
        assertTrue(session.startSet())
        assertEquals(1, motion.calibrations)
        assertEquals(1, detector.calibrations)
        assertEquals(nowMs, session.state.value.setStartedAtMs)
        close()
    }

    @Test
    fun countsRepetitionsAndRecalibratesWhileTheBarbellRests() = runBlocking {
        session.open("sensor-1", scope)
        sensorSample()
        session.startSet()
        val startMs = nowMs

        motionFor(durationMs = 600, velocity = 0.0, acceleration = 0.0)
        assertEquals(2, motion.calibrations)

        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.OUTBOUND, startMs + 600))
        motionFor(durationMs = 800, velocity = 0.6, acceleration = 2.0)
        assertEquals(0.6, session.state.value.velocityMetersPerSecond, 1e-5)
        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.RETURN, startMs + 1_400))
        motionFor(durationMs = 800, velocity = -0.5, acceleration = -2.0)
        assertEquals(1, session.state.value.repetitionCount)
        assertEquals(2, motion.calibrations)

        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.REST, startMs + 2_200))
        motionFor(durationMs = 700, velocity = 0.0, acceleration = 0.0)
        assertEquals(3, motion.calibrations)
        assertEquals(2_200L, session.state.value.currentBottomPauseStartOffsetMs)

        motionFor(durationMs = 200, velocity = 0.3, acceleration = 0.0)
        assertEquals(0.0, session.state.value.velocityMetersPerSecond, 0.0)

        val result = session.finishSet()!!
        assertEquals(startMs, result.startedAtMs)
        assertEquals(1, result.repetitions.size)
        assertEquals(nowMs - startMs, result.durationMs)
        assertTrue(!session.state.value.isSetInProgress)
        assertNull(session.finishSet())
        close()
    }

    @Test
    fun tellsThePhaseDetectorWhereTheBarbellStandsStill() = runBlocking {
        session.open("sensor-1", scope)
        sensorSample()
        assertTrue(session.startSet())

        motionFor(durationMs = 700, velocity = 0.0, acceleration = 0.0)
        assertEquals(listOf(RestPosition.START), detector.toldRests)

        session.finishSet()
        assertEquals(listOf(RestPosition.START, null), detector.toldRests)
        close()
    }

    @Test
    fun ignoresModuleDataWhenNoSetIsInProgress() = runBlocking {
        session.open("sensor-1", scope)
        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.OUTBOUND, nowMs))
        motionFor(durationMs = 400, velocity = 0.0, acceleration = 0.0)

        assertEquals(0, motion.calibrations)
        assertEquals(MovementPhase.OUTBOUND, session.state.value.phase)
        assertTrue(session.state.value.repetitions.isEmpty())
        close()
    }

    @Test
    fun reportsMissingDataAndRestartsTheModulesWhenDataReturns() = runBlocking {
        session.open("sensor-1", scope)
        sensorSample()
        session.startSet()
        sensorSample()
        assertNull(session.state.value.dataMissingSinceMs)

        val lastDataMs = nowMs
        nowMs += 2_000
        session.checkData()
        assertEquals(lastDataMs, session.state.value.dataMissingSinceMs)
        assertTrue(session.tiltModuleIdOf("sensor-1") !in service.modified)

        motion.failCalibration = true
        sensorSample()
        assertNull(session.state.value.dataMissingSinceMs)
        assertEquals(listOf(session.phaseModuleIdOf("sensor-1"), session.motionModuleIdOf("sensor-1")), service.resets)
        assertTrue(session.tiltModuleIdOf("sensor-1") in service.modified)
        assertEquals(1, motion.calibrations)

        motion.failCalibration = false
        sensorSample()
        assertEquals(2, motion.calibrations)
        assertTrue(motion.lastCalibrationSamples.all { it.controllerTimestampUs > lastDataMs * 1_000 })
        sensorSample()
        assertEquals(2, motion.calibrations)

        assertTrue(session.finishSet()!!.hadDataGap)
        close()
    }

    @Test
    fun trustsTheLiveVelocityAfterABreakOnlyOnceTheModuleIsLevelledAtAStop() = runBlocking {
        session.open("sensor-1", scope)
        sensorSample()
        session.startSet()
        sensorSample()
        nowMs += 2_000
        session.checkData()

        sensorSample()
        movingFor(steps = 2)
        assertEquals(2, motion.calibrations)
        assertTrue(!session.state.value.isMotionReliable)

        motionFor(durationMs = 700, velocity = 0.0, acceleration = 0.0)
        assertEquals(3, motion.calibrations)
        assertTrue(session.state.value.isMotionReliable)
        close()
    }

    @Test
    fun trustsTheLiveVelocityAfterACalibrationDespiteTheModuleErrorEstimate() = runBlocking {
        session.open("sensor-1", scope)
        sensorSample()
        assertTrue(session.startSet())
        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.OUTBOUND, nowMs))
        movingFor(steps = 3)
        assertTrue(session.state.value.isMotionReliable)

        movingFor(steps = 70)
        assertTrue(nowMs - 100_000L > DeadLiftSession.LIVE_VELOCITY_TRUST_MS)
        assertTrue(!session.state.value.isMotionReliable)
        close()
    }

    @Test
    fun refreshesLiveVelocityTrustWhenRestCalibrationFallsBackToZeroVelocity() = runBlocking {
        session.open("sensor-1", scope)
        sensorSample()
        assertTrue(session.startSet())
        val startMs = nowMs

        motion.failCalibration = true
        motionFor(durationMs = 700, velocity = 0.0, acceleration = 0.0)
        assertEquals(1, motion.calibrations)
        assertEquals(1, motion.zeroVelocityUpdates)

        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.OUTBOUND, nowMs))
        movingFor(steps = 58)
        assertTrue(nowMs - startMs > DeadLiftSession.LIVE_VELOCITY_TRUST_MS)
        assertTrue(session.state.value.isMotionReliable)

        movingFor(steps = 5)
        assertTrue(!session.state.value.isMotionReliable)
        close()
    }

    @Test
    fun keepsTheLiveVelocityTrustedThroughShortStillStops() = runBlocking {
        session.open("sensor-1", scope)
        sensorSample()
        assertTrue(session.startSet())
        val startMs = nowMs
        val phases = session.phaseModuleIdOf("sensor-1")
        var drift = 0.0
        repeat(5) {
            service.emit(phases, PhaseDetectorState(MovementPhase.OUTBOUND, nowMs))
            motionFor(durationMs = 800, velocity = 0.6 + drift, acceleration = 2.0)
            assertEquals(0.6, session.state.value.velocityMetersPerSecond, 1e-5)
            service.emit(phases, PhaseDetectorState(MovementPhase.REST, nowMs))
            motionFor(durationMs = 300, velocity = drift, acceleration = 0.0)
            service.emit(phases, PhaseDetectorState(MovementPhase.RETURN, nowMs))
            motionFor(durationMs = 1_000, velocity = -0.5 + drift, acceleration = -2.0)
            drift += 0.1
            service.emit(phases, PhaseDetectorState(MovementPhase.REST, nowMs))
            motionFor(durationMs = 300, velocity = drift, acceleration = 0.0)
        }

        assertTrue(nowMs - startMs > DeadLiftSession.LIVE_VELOCITY_TRUST_MS)
        assertEquals(1, motion.calibrations)
        assertTrue(session.state.value.isMotionReliable)
        close()
    }

    @Test
    fun ignoresDataOfOtherModules() = runBlocking {
        session.open("sensor-1", scope)
        nowMs += 2_000
        session.checkData()
        sensorSample(deviceId = "sensor-2")

        assertEquals(100_000L, session.state.value.dataMissingSinceMs)
        assertTrue(service.resets.isEmpty())
        close()
    }

    @Test
    fun removesItsModulesWhenClosed() = runBlocking {
        session.open("sensor-1", scope)
        session.close()

        assertTrue(service.modules.isEmpty())
        assertEquals(1, detector.closed)
        assertEquals(1, motion.closed)
        assertEquals(DeadLiftSessionState(), session.state.value)
        scope.cancel()
    }

    @Test
    fun registersModulesOnEveryChosenDevice() = runBlocking {
        val pair = TwoModules()
        pair.session.open(listOf("sensor-1", "sensor-2"), scope)

        for (deviceId in listOf("sensor-1", "sensor-2")) {
            assertEquals(setOf(deviceId), service.routes[pair.session.phaseModuleIdOf(deviceId)])
            assertEquals(setOf(deviceId), service.routes[pair.session.motionModuleIdOf(deviceId)])
            assertEquals(setOf(deviceId), service.routes[pair.session.tiltModuleIdOf(deviceId)])
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { TwoModules().session.open(listOf("sensor-1", "sensor-1"), scope) }
        }
        pair.session.close()
        assertTrue(service.modules.isEmpty())
        scope.cancel()
    }

    @Test
    fun leadsTheSetWithTheModuleThatSendsClearlyMoreData() = runBlocking {
        val pair = TwoModules()
        val session = pair.session
        session.open(listOf("sensor-1", "sensor-2"), scope)
        repeat(30) {
            sensorSample(deviceId = "sensor-1")
            sensorSample(deviceId = "sensor-2")
            sensorSample(deviceId = "sensor-2")
        }
        assertTrue(session.startSet())
        val startMs = nowMs

        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.OUTBOUND, startMs + 100))
        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.RETURN, startMs + 900))
        assertEquals(MovementPhase.REST, session.state.value.phase)
        assertEquals(0, session.state.value.repetitionCount)

        service.emit(session.phaseModuleIdOf("sensor-2"), PhaseDetectorState(MovementPhase.OUTBOUND, startMs + 120))
        service.emit(session.phaseModuleIdOf("sensor-2"), PhaseDetectorState(MovementPhase.RETURN, startMs + 920))
        assertEquals(MovementPhase.RETURN, session.state.value.phase)
        assertEquals(920L, session.state.value.repetitions.single().endOffsetMs)
        session.close()
        scope.cancel()
    }

    @Test
    fun keepsTheLeaderWhenTheOtherModuleSendsOnlySlightlyMore() = runBlocking {
        val pair = TwoModules()
        val session = pair.session
        session.open(listOf("sensor-1", "sensor-2"), scope)
        repeat(30) {
            sensorSample(deviceId = "sensor-1")
            sensorSample(deviceId = "sensor-2")
        }
        repeat(5) { sensorSample(deviceId = "sensor-2") }
        assertTrue(session.startSet())
        val startMs = nowMs

        service.emit(session.phaseModuleIdOf("sensor-2"), PhaseDetectorState(MovementPhase.OUTBOUND, startMs + 120))
        service.emit(session.phaseModuleIdOf("sensor-2"), PhaseDetectorState(MovementPhase.RETURN, startMs + 920))
        assertEquals(0, session.state.value.repetitionCount)
        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.OUTBOUND, startMs + 100))
        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.RETURN, startMs + 900))
        assertEquals(900L, session.state.value.repetitions.single().endOffsetMs)
        session.close()
        scope.cancel()
    }

    @Test
    fun waitsForTheLeaderThroughAShortBreakInItsData() = runBlocking {
        val pair = TwoModules()
        val session = pair.session
        session.open(listOf("sensor-1", "sensor-2"), scope)
        sensorSample(deviceId = "sensor-1")
        sensorSample(deviceId = "sensor-2")
        assertTrue(session.startSet(SideAssignment("sensor-1", "sensor-2", SideAssignment.Method.MANUAL)))
        val startMs = nowMs

        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.OUTBOUND, startMs + 100))
        service.emit(session.phaseModuleIdOf("sensor-2"), PhaseDetectorState(MovementPhase.OUTBOUND, startMs + 120))
        repeat(20) {
            nowMs += 84
            sensorSample(deviceId = "sensor-2")
        }
        session.checkData()
        assertTrue(service.resets.isEmpty())
        assertEquals(setOf("sensor-1"), session.state.value.missingDeviceIds)
        assertNull(session.state.value.dataMissingSinceMs)

        service.emit(session.phaseModuleIdOf("sensor-2"), PhaseDetectorState(MovementPhase.RETURN, startMs + 1_000))
        assertEquals(MovementPhase.OUTBOUND, session.state.value.phase)
        assertEquals(0, session.state.value.repetitionCount)

        sensorSample(deviceId = "sensor-1")
        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.RETURN, nowMs))
        assertEquals(MovementPhase.RETURN, session.state.value.phase)
        assertEquals(1, session.state.value.repetitionCount)
        session.close()
        scope.cancel()
    }

    @Test
    fun handsTheSetToTheOtherModuleAfterALongBreakFromItsNextPhase() = runBlocking {
        val pair = TwoModules()
        val session = pair.session
        session.open(listOf("sensor-1", "sensor-2"), scope)
        sensorSample(deviceId = "sensor-1")
        sensorSample(deviceId = "sensor-2")
        assertTrue(session.startSet(SideAssignment("sensor-1", "sensor-2", SideAssignment.Method.MANUAL)))
        val startMs = nowMs

        service.emit(session.phaseModuleIdOf("sensor-1"), PhaseDetectorState(MovementPhase.OUTBOUND, startMs + 100))
        service.emit(session.phaseModuleIdOf("sensor-2"), PhaseDetectorState(MovementPhase.OUTBOUND, startMs + 120))
        repeat(29) {
            nowMs += 84
            sensorSample(deviceId = "sensor-2")
        }
        session.checkData()
        service.emit(session.phaseModuleIdOf("sensor-2"), PhaseDetectorState(MovementPhase.RETURN, startMs + 2_950))
        assertEquals(0, session.state.value.repetitionCount)

        repeat(2) {
            nowMs += 84
            sensorSample(deviceId = "sensor-2")
        }
        assertTrue(nowMs - startMs > DeadLiftSession.LEADER_LOSS_MS)
        session.checkData()
        assertEquals(0, session.state.value.repetitionCount)

        service.emit(session.phaseModuleIdOf("sensor-2"), PhaseDetectorState(MovementPhase.REST, startMs + 3_000))
        assertEquals(0, session.state.value.repetitionCount)
        service.emit(session.phaseModuleIdOf("sensor-2"), PhaseDetectorState(MovementPhase.RETURN, startMs + 3_400))
        assertEquals(MovementPhase.RETURN, session.state.value.phase)
        assertEquals(3_000L, session.state.value.repetitions.single().endOffsetMs)

        nowMs += 2_000
        session.checkData()
        assertEquals(setOf("sensor-1", "sensor-2"), session.state.value.missingDeviceIds)
        assertEquals(nowMs - 2_000, session.state.value.dataMissingSinceMs)
        session.close()
        scope.cancel()
    }

    @Test
    fun startsASetWhenOneOfTwoModulesCanBeCalibrated() = runBlocking {
        val pair = TwoModules()
        val session = pair.session
        session.open(listOf("sensor-1", "sensor-2"), scope)
        sensorSample(deviceId = "sensor-1")
        assertTrue(session.startSet())
        assertEquals(listOf(1, 0), pair.motions.map { it.calibrations })
        assertEquals(listOf(1, 0), pair.detectors.map { it.calibrations })

        sensorSample(deviceId = "sensor-2")
        sensorSample(deviceId = "sensor-2")
        assertEquals(listOf(1, 1), pair.motions.map { it.calibrations })
        assertEquals(listOf(1, 1), pair.detectors.map { it.calibrations })
        for ((index, deviceId) in listOf("sensor-1", "sensor-2").withIndex()) {
            assertEquals(listOf(deviceId), pair.motions[index].lastCalibrationSamples.map { it.deviceId })
            assertEquals(pair.motions[index].lastCalibrationSamples, pair.detectors[index].lastCalibrationSamples)
        }

        assertTrue(session.finishSet()!!.hadDataGap)
        session.close()
        scope.cancel()
    }

    @Test
    fun rejectsSidesOfOtherModules() = runBlocking {
        val pair = TwoModules()
        pair.session.open(listOf("sensor-1", "sensor-2"), scope)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { pair.session.startSet(SideAssignment("sensor-1", "sensor-3", SideAssignment.Method.MANUAL)) }
        }
        pair.session.close()
        scope.cancel()
    }

    @Test
    fun showsTheLiveVelocityOfTheLeadingModule() = runBlocking {
        val pair = TwoModules()
        val session = pair.session
        session.open(listOf("sensor-1", "sensor-2"), scope)
        sensorSample(deviceId = "sensor-1")
        sensorSample(deviceId = "sensor-2")
        assertTrue(session.startSet())
        service.emit(session.motionModuleIdOf("sensor-1"), MotionState(velY = 0.6, estimationStatus = MotionStatus.UNRELIABLE))
        service.emit(session.motionModuleIdOf("sensor-2"), MotionState(velY = 0.4, estimationStatus = MotionStatus.UNRELIABLE))
        assertEquals(0.6, session.state.value.velocityMetersPerSecond, 1e-9)
        assertTrue(session.state.value.isMotionReliable)

        repeat(8) {
            nowMs += 84
            sensorSample(deviceId = "sensor-2")
        }
        session.checkData()
        service.emit(session.motionModuleIdOf("sensor-2"), MotionState(velY = 0.45, estimationStatus = MotionStatus.UNRELIABLE))
        assertEquals(setOf("sensor-1"), session.state.value.missingDeviceIds)
        assertEquals(0.45, session.state.value.velocityMetersPerSecond, 1e-9)
        assertTrue(session.state.value.isMotionReliable)
        session.close()
        scope.cancel()
    }

    @Test
    fun showsTheTiltOfTheBarbellAgainstItsTiltOnTheFloor() = runBlocking {
        session.open("sensor-1", scope)
        rightEndUpDegrees = 4.0
        repeat(150) { sensorSample() }
        assertTrue(session.startSet())
        assertNull(session.state.value.tiltDegrees)

        repeat(30) { sensorSample() }
        motionFor(durationMs = 16, velocity = 0.0, acceleration = 0.0)
        assertEquals(0.0, session.state.value.tiltDegrees!!, 0.05)

        rightEndUpDegrees = 7.0
        repeat(150) { sensorSample() }
        motionFor(durationMs = 16, velocity = 0.0, acceleration = 0.0)
        assertEquals(3.0, session.state.value.tiltDegrees!!, 0.1)
        close()
    }

    /** Session over two modules, each with its own fake phase detector and motion module. */
    private inner class TwoModules {
        val detectors = mutableListOf<FakePhaseDetector>()
        val motions = mutableListOf<FakeMotionModule>()
        val session = DeadLiftSession(
            modules = service,
            sensorData = sensorData,
            createPhaseDetector = { FakePhaseDetector().also { detectors += it } },
            createMotionModule = { FakeMotionModule().also { motions += it } },
            createTiltModule = { BarbellCenterTiltModule(it) },
            clock = { nowMs },
            finishDelayMs = 0,
            watchdogPeriodMs = 3_600_000,
        )

        /** Barbell standing still at the module [deviceId]. */
        suspend fun stillFor(durationMs: Long, deviceId: String) {
            val endMs = nowMs + durationMs
            while (nowMs < endMs) {
                nowMs += 16
                emitSensorSample(deviceId)
                service.emit(session.motionModuleIdOf(deviceId), MotionState(velY = nowMs % 1_000 * 1e-9, estimationStatus = MotionStatus.TRACKING))
            }
        }
    }

    private suspend fun motionFor(durationMs: Long, velocity: Double, acceleration: Double) {
        val endMs = nowMs + durationMs
        while (nowMs < endMs) {
            nowMs += 16
            emitSensorSample("sensor-1")
            motion.current = MotionState(
                velY = velocity + nowMs % 1_000 * 1e-9,
                accY = acceleration,
                estimationStatus = MotionStatus.TRACKING,
            )
            service.emit(session.motionModuleIdOf("sensor-1"), motion.current)
        }
    }

    /** Barbell in motion without stops; the module marks its velocity unreliable, as it does during a repetition. */
    private suspend fun movingFor(steps: Int) {
        repeat(steps) { step ->
            nowMs += 150
            sensorSample()
            service.emit(session.motionModuleIdOf("sensor-1"), MotionState(velY = 0.4 + step * 1e-3, estimationStatus = MotionStatus.UNRELIABLE))
        }
    }

    /**
     * One sample of a module mounted with its Z axis along the barbell, towards the left end, see
     * [DeadLiftSession.tiltConfigurationOf].
     */
    private suspend fun sensorSample(deviceId: String = "sensor-1") {
        nowMs += 16
        emitSensorSample(deviceId)
    }

    private suspend fun emitSensorSample(deviceId: String) {
        val zElevation = Math.toRadians(-rightEndUpDegrees)
        val sample = ImuData(
            deviceId = deviceId,
            controllerTimestampUs = nowMs * 1_000,
            receptionTimestampUs = nowMs * 1_000,
            refreshHz = 66,
            accelRangeRaw = 1,
            gyroRangeRaw = 1,
            gyroX = 0,
            gyroY = 0,
            gyroZ = 0,
            accelX = 0,
            accelY = (8_192 * cos(zElevation)).toInt().toShort(),
            accelZ = (8_192 * sin(zElevation)).toInt().toShort(),
        )
        sensorData.emit(sample)
        service.route(sample)
    }

    private suspend fun close() {
        session.close()
        scope.cancel()
    }

    private class FakeModuleService : IModuleService {
        val modules = mutableMapOf<String, IModule<ImuData, *>>()
        val routes = mutableMapOf<String, Set<String>>()
        val resets = mutableListOf<String>()
        val modified = mutableListOf<String>()
        private val states = mutableMapOf<String, MutableStateFlow<Any?>>()

        fun emit(identifier: String, state: Any) {
            (modules[identifier] as? FakePhaseDetector)?.current = state as PhaseDetectorState
            states.getValue(identifier).value = state
        }

        /** Passes [data] to the real tilt modules routed to its device; the fake modules follow [emit] only. */
        fun route(data: ImuData) {
            for ((identifier, module) in modules) {
                if (module is IBarbelTiltCenter && data.deviceId in routes.getValue(identifier)) {
                    states.getValue(identifier).value = module.update(listOf(data))
                }
            }
        }

        override suspend fun cancel() = Unit

        @Suppress("UNCHECKED_CAST")
        override suspend fun <State : Any> registerModule(
            moduleBuilder: () -> IModule<ImuData, State>,
            routes: Set<String>,
            identifier: String,
            stateType: KClass<State>,
        ): StateFlow<State?> {
            val module = moduleBuilder().also { it.onStart() }
            modules[identifier] = module
            this.routes[identifier] = routes
            val flow = MutableStateFlow<Any?>(module.getState())
            states[identifier] = flow
            return flow as StateFlow<State?>
        }

        override suspend fun deregisterModule(identifier: String) {
            requireNotNull(modules.remove(identifier)).onClose()
        }

        override suspend fun contains(identifier: String): Boolean = identifier in modules

        @Suppress("UNCHECKED_CAST")
        override suspend fun <State : Any> modifyModule(
            identifier: String,
            stateType: KClass<State>,
            modifierModule: (IModule<ImuData, State>) -> Unit,
        ) {
            val module = modules.getValue(identifier) as IModule<ImuData, State>
            modified += identifier
            modifierModule(module)
            states.getValue(identifier).value = module.getState()
        }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <State : Any> getModuleState(identifier: String, stateType: KClass<State>): StateFlow<State?> =
            states.getValue(identifier) as StateFlow<State?>

        override suspend fun resetModule(identifier: String) {
            resets += identifier
            states.getValue(identifier).value = modules.getValue(identifier).reset()
        }
    }

    private inner class FakePhaseDetector : IPhaseDetectorModule {
        var calibrations = 0
        var lastCalibrationSamples = emptyList<ImuData>()
        var closed = 0
        var current = PhaseDetectorState(MovementPhase.REST, 0)
        val toldRests = mutableListOf<RestPosition?>()

        override fun setRestingAt(position: RestPosition?) {
            toldRests += position
        }

        override fun calibrate(samples: List<ImuData>) {
            lastCalibrationSamples = samples
            calibrations++
            current = PhaseDetectorState(MovementPhase.REST, nowMs)
        }

        override fun onClose() {
            closed++
        }

        override fun update(data: List<ImuData>): PhaseDetectorState = current

        override fun getState(): PhaseDetectorState = current

        override fun reset(): PhaseDetectorState = current
    }

    private class FakeMotionModule : IMotionModule {
        var current = MotionState()
        var failCalibration = false
        var calibrations = 0
        var lastCalibrationSamples = emptyList<ImuData>()
        var zeroVelocityUpdates = 0
        var closed = 0

        override fun zeroVelocityUpdate() {
            zeroVelocityUpdates++
            current = current.copy(velX = 0.0, velY = 0.0, velZ = 0.0)
        }

        override fun calibrate(samples: List<ImuData>) {
            check(!failCalibration) { "Calibration requires sensor samples" }
            lastCalibrationSamples = samples
            calibrations++
            current = MotionState(estimationStatus = MotionStatus.TRACKING)
        }

        override fun onClose() {
            closed++
        }

        override fun update(data: List<ImuData>): MotionState = current

        override fun getState(): MotionState = current

        override fun reset(): MotionState = MotionState().also { current = it }
    }
}
