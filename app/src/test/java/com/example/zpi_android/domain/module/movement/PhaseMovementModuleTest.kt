package com.example.zpi_android.domain.module.movement

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Powtórzenia i pauzy z faz silnika Sławka: reguła cyklu i pauz ([PhaseSegmenter]) oraz moduł na interfejsie
 * [IPhaseDetectorModule] ([PhaseMovementModule]) z atrapą detektora.
 */
class PhaseMovementModuleTest {

    @Test
    fun deadliftCycleStartingAtTheBottomIsOneRep() {
        val segmenter = PhaseSegmenter()
        listOf(
            0L to MovementPhase.REST, 1_000L to MovementPhase.OUTBOUND, 2_000L to MovementPhase.REST, // wyprost
            3_000L to MovementPhase.RETURN, 4_000L to MovementPhase.REST,
        ).forEach { (time, phase) -> segmenter.onLabel(phase, time) }
        assertEquals(listOf(1_000L to 4_000L), segmenter.reps.map { it.startOffsetMs to it.endOffsetMs })
    }

    @Test
    fun squatCycleStartingAtTheTopIsOneRepWithBottomPause() {
        // pauza (góra) → w dół → pauza (dół) → w górę → pauza (góra)
        val segmenter = PhaseSegmenter()
        listOf(
            0L to MovementPhase.REST, 1_000L to MovementPhase.RETURN, 2_000L to MovementPhase.REST,
            3_500L to MovementPhase.OUTBOUND, 4_500L to MovementPhase.REST, 7_000L to MovementPhase.RETURN,
        ).forEach { (time, phase) -> segmenter.onLabel(phase, time) }
        assertEquals(listOf(1_000L to 4_500L), segmenter.reps.map { it.startOffsetMs to it.endOffsetMs })
        // Pauza tylko na dole (1,5 s); 2,5 s w górze się nie liczy.
        assertEquals(listOf(PauseInterval(2_000, 1_500)), segmenter.pauseState(nowMs = 7_000).pauses)
    }

    @Test
    fun repsWithoutStopFollowEachOther() {
        val segmenter = PhaseSegmenter()
        listOf(
            0L to MovementPhase.REST, 1_000L to MovementPhase.OUTBOUND, 2_000L to MovementPhase.RETURN,
            3_000L to MovementPhase.OUTBOUND, 4_000L to MovementPhase.RETURN, 5_000L to MovementPhase.REST,
        ).forEach { (time, phase) -> segmenter.onLabel(phase, time) }
        assertEquals(listOf(1_000L to 3_000L, 3_000L to 5_000L), segmenter.reps.map { it.startOffsetMs to it.endOffsetMs })
    }

    @Test
    fun oneDirectionAndTwitchesAreNotReps() {
        val segmenter = PhaseSegmenter()
        listOf(
            0L to MovementPhase.OUTBOUND, 600L to MovementPhase.REST, 1_000L to MovementPhase.OUTBOUND, 1_500L to MovementPhase.REST,
        ).forEach { (time, phase) -> segmenter.onLabel(phase, time) }
        assertEquals(0, segmenter.reps.size)
        segmenter.onLabel(MovementPhase.RETURN, 3_000)
        segmenter.onLabel(MovementPhase.REST, 3_100)
        // Cykl z dwoma ruchami w górę i jednym w dół – jedno powtórzenie od pierwszego ruchu.
        assertEquals(listOf(0L to 3_100L), segmenter.reps.map { it.startOffsetMs to it.endOffsetMs })
        val short = PhaseSegmenter()
        listOf(0L to MovementPhase.OUTBOUND, 100L to MovementPhase.RETURN, 300L to MovementPhase.REST)
            .forEach { (time, phase) -> short.onLabel(phase, time) }
        assertEquals(0, short.reps.size)
    }

    @Test
    fun repeatedLabelsCountTheCycleOnce() {
        // Silnik może zgłaszać tę samą fazę dla każdej próbki.
        val segmenter = PhaseSegmenter()
        var time = 0L
        listOf(MovementPhase.REST to 5, MovementPhase.OUTBOUND to 8, MovementPhase.RETURN to 8, MovementPhase.REST to 20)
            .forEach { (phase, count) -> repeat(count) { segmenter.onLabel(phase, time); time += 100 } }
        assertEquals(1, segmenter.reps.size)
    }

    @Test
    fun bottomPauseIsLiveAndCompletedOnMovement() {
        val segmenter = PhaseSegmenter()
        segmenter.onLabel(MovementPhase.REST, 0) // ustawianie się – nie pauza
        assertFalse(segmenter.pauseState(nowMs = 3_000).isPaused)
        segmenter.onLabel(MovementPhase.OUTBOUND, 3_000)
        segmenter.onLabel(MovementPhase.RETURN, 4_000)
        segmenter.onLabel(MovementPhase.REST, 5_000)
        assertFalse(segmenter.pauseState(nowMs = 5_500).isPaused)
        val live = segmenter.pauseState(nowMs = 6_500)
        assertTrue(live.isPaused)
        assertEquals(1_500L, live.currentPauseMillis)
        segmenter.onLabel(MovementPhase.OUTBOUND, 7_000)
        val done = segmenter.pauseState(nowMs = 7_100)
        assertFalse(done.isPaused)
        assertEquals(listOf(PauseInterval(5_000, 2_000)), done.pauses)
        assertEquals(1, done.pauseCount)
        assertEquals(2_000L, done.lastPauseMillis)
    }

    @Test
    fun moduleCountsRepsAndPausesFromDetectorPhases() {
        val detector = ScriptedDetector(plan = ::deadliftPlan)
        val module = PhaseMovementModule(detectorFactory = { detector })
        module.onStart()
        // Licznik modułu przekręca się (32 bity) w trakcie serii.
        val start = 0xFFFF_FFFFL - 7_000_000L
        fun sample(index: Long) = ImuData("dev", (start + index * 10_000L) and 0xFFFF_FFFFL, index * 10_000L, 100, 1, 1, 0, -8192, 0, 0, 0, 0)

        var index = 0L
        repeat(500) { module.update(listOf(sample(index++))) }
        assertEquals(PhaseEngineStatus.CALIBRATING, module.getState().status)
        module.calibrate()
        assertEquals(1, detector.calibrations)
        assertEquals(PhaseEngineStatus.ACTIVE, module.getState().status)
        // 32 s, paczki po dwie próbki w odwrotnej kolejności (ModuleService nie gwarantuje kolejności).
        repeat(1_600) { module.update(listOf(sample(index++), sample(index++)).reversed()) }

        val state = module.getState()
        assertEquals(3, state.reps.count)
        // Kalibracja kończy się na próbce z 4,99 s; potem 2 s bezruchu, 0,8 s w górę + 1,2 s w górze + 0,8 s w dół.
        // Faza przychodzi 3 próbki (30 ms) później.
        val first = state.reps.reps.first()
        assertEquals(7_020.0, first.startOffsetMs.toDouble(), 15.0)
        assertEquals(9_820.0, first.endOffsetMs.toDouble(), 15.0)
        // Pauzy na dole: 1,5 s i 3 s zakończone, trzecia trwa; wyprost 1,2 s nie jest pauzą.
        assertEquals(listOf(15L, 30L), state.pause.pauses.map { (it.durationMs + 50) / 100 })
        assertTrue(state.pause.isPaused)
        assertEquals(3, state.pause.pauseCount)
        assertTrue(state.restIntervals.size >= 7)

        assertEquals(PhaseEngineStatus.CALIBRATING, module.reset().status)
        assertEquals(0, module.getState().reps.count)
    }

    @Test
    fun detectorThatFailsToStartMarksUnavailableAndNeverThrows() {
        val module = PhaseMovementModule(detectorFactory = { error("brak modelu") })
        module.onStart()
        assertEquals(PhaseEngineStatus.UNAVAILABLE, module.reset().status)
        assertTrue(module.getState().problem!!.contains("brak modelu"))
        module.update(listOf(ImuData("dev", 0, 0, 100, 1, 1, 0, -8192, 0, 0, 0, 0)))
        module.calibrate()
        assertEquals(PhaseEngineStatus.UNAVAILABLE, module.getState().status)
    }

    @Test
    fun failedCalibrationMarksUnavailable() {
        val module = PhaseMovementModule(detectorFactory = { ScriptedDetector(failCalibration = true) { MovementPhase.REST } })
        module.onStart()
        module.update(listOf(ImuData("dev", 0, 0, 100, 1, 1, 0, -8192, 0, 0, 0, 0)))
        module.calibrate()
        assertEquals(PhaseEngineStatus.UNAVAILABLE, module.getState().status)
    }

    /** Martwy ciąg: 2 s bezruchu, 3 powtórzenia (w 1. dłuższy wyprost), pauzy na dole 1,5 / 3 / 1,5 s. */
    private fun deadliftPlan(ms: Long): MovementPhase {
        var t = ms - 2_000
        if (t < 0) return MovementPhase.REST
        repeat(3) { rep ->
            if (t < 800) return MovementPhase.OUTBOUND
            val top = if (rep == 0) 1_200 else 500
            if (t < 800 + top) return MovementPhase.REST
            if (t < 1_600 + top) return MovementPhase.RETURN
            val rest = if (rep == 1) 3_000 else 1_500
            if (t < 1_600 + top + rest) return MovementPhase.REST
            t -= 1_600 + top + rest
        }
        return MovementPhase.REST
    }

    /**
     * Atrapa detektora na interfejsie Sławka: faza z planu (ms od próbki kalibracji, czas modułu), zgłaszana z opóźnieniem
     * [lag] próbek jak w HMM.
     */
    private class ScriptedDetector(
        private val lag: Int = 3,
        private val failCalibration: Boolean = false,
        private val plan: (Long) -> MovementPhase,
    ) : IPhaseDetectorModule {
        var calibrations = 0
        private var first: Long? = null
        private var origin: Long? = null
        private var lastSample: ImuData? = null
        private val pending = ArrayDeque<Long>()
        private var state = PhaseDetectorState(MovementPhase.REST)

        override fun update(data: List<ImuData>): PhaseDetectorState {
            for (sample in data) {
                val start = first ?: sample.controllerTimestampUs.also { first = it }
                val time = start + ((sample.controllerTimestampUs - start) and 0xFFFF_FFFFL)
                lastSample = sample
                val calibratedAt = origin ?: continue
                pending.addLast(time)
                if (pending.size > lag) {
                    val phase = plan((pending.removeFirst() - calibratedAt) / 1_000)
                    if (phase != state.phase) state = PhaseDetectorState(phase)
                }
            }
            return state
        }

        override fun calibrate() {
            check(!failCalibration) { "zły zakres czujnika" }
            val sample = checkNotNull(lastSample) { "brak próbki" }
            calibrations++
            val start = first ?: sample.controllerTimestampUs
            origin = start + ((sample.controllerTimestampUs - start) and 0xFFFF_FFFFL)
            pending.clear()
            state = PhaseDetectorState(MovementPhase.REST)
        }

        override fun getState(): PhaseDetectorState = state
        override fun reset(): PhaseDetectorState {
            origin = null
            first = null
            pending.clear()
            state = PhaseDetectorState(MovementPhase.REST)
            return state
        }
    }
}
