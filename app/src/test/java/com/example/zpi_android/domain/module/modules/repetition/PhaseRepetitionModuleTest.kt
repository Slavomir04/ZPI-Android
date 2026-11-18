package com.example.zpi_android.domain.module.modules.repetition

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.MovementPhase.OUTBOUND
import com.example.zpi_android.domain.module.modules.phase.MovementPhase.REST
import com.example.zpi_android.domain.module.modules.phase.MovementPhase.RETURN
import com.example.zpi_android.domain.module.modules.phase.PhaseDetectorState
import com.example.zpi_android.domain.module.modules.repetition.impl.PhaseRepetitionModule
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Test

class PhaseRepetitionModuleTest {

    @Test
    fun shouldCountUpThenDownCyclesAndBottomPausesForLiftStartingAtTheBottom() {
        val state = run(
            listOf(REST to 1_000, OUTBOUND to 1_000, REST to 800, RETURN to 1_000, REST to 1_500,
                OUTBOUND to 1_000, REST to 800, RETURN to 1_000, REST to 2_000),
        )

        assertEquals(2, state.repetitionCount)
        assertEquals(listOf(1_000L to 3_800L, 5_300L to 8_100L), state.repetitions.map { it.startMs to it.endMs })
        assertEquals(listOf(BottomPause(3_800, 5_300)), state.bottomPauses)
        state.repetitions.forEach { repetition ->
            assertEquals(MEAN_VELOCITY, requireNotNull(repetition.meanConcentricVelocityMetersPerSecond), VELOCITY_TOLERANCE)
            assertEquals(PEAK_VELOCITY, requireNotNull(repetition.peakConcentricVelocityMetersPerSecond), VELOCITY_TOLERANCE)
        }
    }

    @Test
    fun shouldCountDownThenUpCyclesAndIgnoreTopPausesForLiftStartingAtTheTop() {
        val state = run(
            listOf(REST to 1_000, RETURN to 1_000, REST to 1_000, OUTBOUND to 1_000, REST to 1_000,
                RETURN to 1_000, OUTBOUND to 1_000, REST to 2_000),
        )

        assertEquals(2, state.repetitionCount)
        assertEquals(listOf(1_000L to 4_000L, 5_000L to 7_000L), state.repetitions.map { it.startMs to it.endMs })
        assertEquals(listOf(BottomPause(2_000, 3_000)), state.bottomPauses)
        assertEquals(PEAK_VELOCITY, requireNotNull(state.repetitions[0].peakConcentricVelocityMetersPerSecond), VELOCITY_TOLERANCE)
    }

    @Test
    fun shouldRemoveIntegrationDriftBetweenRests() {
        val phases = listOf(REST to 1_000, OUTBOUND to 1_000, REST to 1_000, RETURN to 1_000, REST to 2_000)

        val state = run(phases, accelerationBias = 0.3)

        val repetition = state.repetitions.single()
        assertEquals(MEAN_VELOCITY, requireNotNull(repetition.meanConcentricVelocityMetersPerSecond), VELOCITY_TOLERANCE)
        assertEquals(PEAK_VELOCITY, requireNotNull(repetition.peakConcentricVelocityMetersPerSecond), VELOCITY_TOLERANCE)
    }

    @Test
    fun shouldUseTimeWhenPhaseStartedInsteadOfWhenItWasDecided() {
        val phases = listOf(REST to 1_000, OUTBOUND to 1_000, REST to 500, RETURN to 1_000, REST to 1_200,
            OUTBOUND to 1_000, REST to 500, RETURN to 1_000, REST to 2_000)

        val immediate = run(phases, decisionLagMs = 0)
        val delayed = run(phases, decisionLagMs = 700)

        assertEquals(immediate.repetitions, delayed.repetitions)
        assertEquals(immediate.bottomPauses, delayed.bottomPauses)
        assertEquals(1_200L, delayed.bottomPauses.single().durationMs)
    }

    @Test
    fun shouldCountRepetitionInterruptedByEndOfSetAfterFinish() {
        val phases = listOf(REST to 1_000, OUTBOUND to 1_000, REST to 500, RETURN to 1_000)
        val module = PhaseRepetitionModule(ScheduledPhaseDetector(phases, decisionLagMs = 700))

        samples(phases, accelerationBias = 0.0).chunked(7).forEach { module.update(it) }

        assertEquals(0, module.getState().repetitionCount)
        assertEquals(1, module.finish().repetitionCount)
    }

    @Test
    fun shouldCalibrateVelocityOnStillSamplesBeforeCalibrate() {
        val phases = listOf(REST to 1_000, OUTBOUND to 1_000, REST to 1_000, RETURN to 1_000, REST to 2_000)
        val module = PhaseRepetitionModule(ScheduledPhaseDetector(phases, decisionLagMs = 700))
        val samples = samples(phases, accelerationBias = 0.0)

        module.update(samples.filter { it.controllerTimestampUs < 900_000 })
        module.calibrate()
        module.update(samples.filter { it.controllerTimestampUs >= 900_000 })

        assertEquals(PEAK_VELOCITY, requireNotNull(module.getState().repetitions.single().peakConcentricVelocityMetersPerSecond), VELOCITY_TOLERANCE)
    }

    @Test
    fun shouldReportVelocityTrailingTheNewestSampleByDisplayDelay() {
        val phases = listOf(REST to 1_000, OUTBOUND to 1_000, REST to 1_000)
        val module = PhaseRepetitionModule(ScheduledPhaseDetector(phases, decisionLagMs = 700))
        val samples = samples(phases, accelerationBias = 0.0)

        val state = module.update(samples.filter { it.controllerTimestampUs <= 2_200_000 })

        assertEquals(1_500L, state.velocityAtMs)
        assertEquals(PEAK_VELOCITY, state.velocityMetersPerSecond, VELOCITY_TOLERANCE)
    }

    private fun run(
        phases: List<Pair<MovementPhase, Int>>,
        decisionLagMs: Long = 700,
        accelerationBias: Double = 0.0,
    ): RepetitionState {
        val module = PhaseRepetitionModule(ScheduledPhaseDetector(phases, decisionLagMs))
        samples(phases, accelerationBias).chunked(7).forEach { module.update(it) }
        return module.getState()
    }

    /** Barbell moving along the sensor Z axis; up and down movements of [AMPLITUDE] * sin over the phase duration. */
    private fun samples(phases: List<Pair<MovementPhase, Int>>, accelerationBias: Double): List<ImuData> {
        val result = mutableListOf<ImuData>()
        var phaseStartMs = 0
        for ((phase, durationMs) in phases) {
            for (offsetMs in 0 until durationMs step SAMPLE_INTERVAL_MS) {
                val progress = offsetMs.toDouble() / durationMs
                val acceleration = when (phase) {
                    OUTBOUND -> AMPLITUDE * sin(2 * PI * progress) + accelerationBias
                    RETURN -> -AMPLITUDE * sin(2 * PI * progress) + accelerationBias
                    else -> 0.0
                }
                result += sample((phaseStartMs + offsetMs) * 1_000L, acceleration)
            }
            phaseStartMs += durationMs
        }
        return result
    }

    private fun sample(timeUs: Long, verticalAcceleration: Double) = ImuData(
        deviceId = "sensor",
        controllerTimestampUs = timeUs,
        receptionTimestampUs = timeUs + 5_000,
        refreshHz = 1_000 / SAMPLE_INTERVAL_MS,
        accelRangeRaw = 1,
        gyroRangeRaw = 1,
        accelX = 0,
        accelY = 0,
        accelZ = ((GRAVITY + verticalAcceleration) / GRAVITY * 8_192).roundToInt().toShort(),
        gyroX = 0,
        gyroY = 0,
        gyroZ = 0,
    )

    /** Reports each phase only [decisionLagMs] after it started, with the time at which it started. */
    private class ScheduledPhaseDetector(
        phases: List<Pair<MovementPhase, Int>>,
        private val decisionLagMs: Long,
    ) : IPhaseDetectorModule {
        private val starts = phases.runningFold(0L) { start, (_, duration) -> start + duration }
            .zip(phases.map { it.first })
        private var state = PhaseDetectorState(REST, 0)

        override fun update(data: List<ImuData>): PhaseDetectorState {
            val newest = data.maxOfOrNull { it.controllerTimestampUs / 1_000 } ?: return state
            val (startMs, phase) = starts.lastOrNull { it.first <= newest - decisionLagMs } ?: return state
            if (phase != state.phase) state = PhaseDetectorState(phase, startMs)
            return state
        }

        override fun getState(): PhaseDetectorState = state

        override fun calibrate() = Unit

        override fun reset(): PhaseDetectorState {
            state = PhaseDetectorState(REST, 0)
            return state
        }
    }

    private companion object {
        const val SAMPLE_INTERVAL_MS = 10
        const val GRAVITY = 9.80665
        const val AMPLITUDE = 3.0
        const val MEAN_VELOCITY = AMPLITUDE * 1.0 / (2 * PI)
        const val PEAK_VELOCITY = AMPLITUDE * 1.0 / PI
        const val VELOCITY_TOLERANCE = 0.03
    }
}
