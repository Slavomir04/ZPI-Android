package com.example.zpi_android.domain.module.modules.phase

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.BMI270HmmPhaseDetector
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.HmmModelConfig
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.PhaseClassifier
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class BMI270HmmPhaseDetectorTimestampTest {
    @Test
    fun phaseEntryUsesSampleTimeBeforeHmmAndProcessingDelays() {
        val clock = TestClock()
        val detector = createDetector(clock)
        try {
            detector.onStart()
            for (index in 0..20) {
                // Processing happens several seconds after reception, with changing delays.
                clock.epochMillis = EPOCH_MS + index * 100L + 5_000 + index * 17L
                clock.elapsedUs = RECEPTION_US + (clock.epochMillis - EPOCH_MS) * 1_000L
                val previous = detector.getState()
                val previousRealtime = detector.getRealtimeState()
                val state = detector.update(listOf(sample(
                    CONTROLLER_US + index * 100_000L,
                    RECEPTION_US + index * 100_000L,
                    if (index in 2..11) 100 else 0,
                )))
                when {
                    index >= 19 -> {
                        assertEquals(MovementPhase.REST, state.phase)
                        assertEquals(EPOCH_MS + 1_200, state.timestamp)
                    }
                    index >= 9 -> {
                        assertEquals(MovementPhase.OUTBOUND, state.phase)
                        assertEquals(EPOCH_MS + 200, state.timestamp)
                    }
                }
                val realtime = detector.getRealtimeState()
                if (index >= 2) {
                    assertEquals(if (index < 12) MovementPhase.OUTBOUND else MovementPhase.REST, realtime.phase)
                    assertEquals(EPOCH_MS + if (index < 12) 200 else 1_200, realtime.timestamp)
                }
                if (previous.phase == state.phase) assertSame(previous, state)
                if (previousRealtime.phase == realtime.phase) assertSame(previousRealtime, realtime)
            }
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun sharedReceptionBatchAcrossControllerWrapUsesSampleTime() {
        val clock = TestClock()
        val detector = createDetector(clock)
        val start = 0x1_0000_0000L - 150_000
        try {
            detector.onStart()
            val state = detector.update((0..19).map { index ->
                sample(
                    (start + index * 100_000L) and 0xFFFF_FFFFL,
                    RECEPTION_US + 1_900_000,
                    if (index in 2..11) 100 else 0,
                )
            }.reversed())

            assertEquals(MovementPhase.REST, state.phase)
            assertEquals(EPOCH_MS + 1_200, state.timestamp)
            assertEquals(EPOCH_MS + 1_200, detector.getRealtimeState().timestamp)
            assertEquals(start + 1_200_000, requireNotNull(detector.latestPrediction).sampleTimestampUs)
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun splittingTheFirstBleFrameIntoIndividualUpdatesDoesNotShiftPhaseEntry() {
        val detector = createDetector(TestClock())
        try {
            detector.onStart()
            // One 100 Hz BLE frame is delivered to the module one sample at a time.
            for (index in 0..9) {
                detector.update(listOf(sample(
                    CONTROLLER_US + index * 10_000L,
                    RECEPTION_US + 90_000,
                    0,
                )))
            }
            for (index in 1..10) {
                detector.update(listOf(sample(
                    CONTROLLER_US + index * 100_000L,
                    RECEPTION_US + index * 100_000L,
                    if (index >= 2) 100 else 0,
                )))
            }

            assertEquals(MovementPhase.OUTBOUND, detector.getState().phase)
            assertEquals(EPOCH_MS + 200, detector.getState().timestamp)
            assertEquals(EPOCH_MS + 200, detector.getRealtimeState().timestamp)
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun aLessDelayedReceptionRefinesTheTimeOfTheSamePhaseEntry() {
        val detector = createDetector(TestClock())
        try {
            detector.onStart()
            val first = detector.update((0..9).map { index ->
                sample(
                    CONTROLLER_US + index * 100_000L,
                    RECEPTION_US + 900_000 + 300_000,
                    if (index >= 2) 100 else 0,
                )
            })
            assertEquals(MovementPhase.OUTBOUND, first.phase)
            assertEquals(EPOCH_MS + 500, first.timestamp)

            // The next frame has only 20 ms of transport delay instead of 300 ms.
            val refined = detector.update(listOf(sample(
                CONTROLLER_US + 1_300_000,
                RECEPTION_US + 1_300_000 + 20_000,
                100,
            )))

            assertEquals(first.phase, refined.phase)
            assertEquals(EPOCH_MS + 220, refined.timestamp)
            assertEquals(EPOCH_MS + 220, detector.getRealtimeState().timestamp)
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun interpolatedPhaseEntryUsesGridTimeInsteadOfEndpointReception() {
        val clock = TestClock()
        val detector = createDetector(clock, lag = 2)
        try {
            detector.onStart()
            detector.update(listOf(sample(CONTROLLER_US, RECEPTION_US, 0)))
            detector.update(listOf(sample(CONTROLLER_US + 550_000, RECEPTION_US + 550_000, 550)))

            assertEquals(MovementPhase.OUTBOUND, detector.getState().phase)
            assertEquals(EPOCH_MS + 100, detector.getState().timestamp)
            assertEquals(EPOCH_MS + 100, detector.getRealtimeState().timestamp)
            assertEquals(250_000L, requireNotNull(detector.latestPrediction).latencyUs)
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun rejectedSamplesDoNotSetTheClockReference() {
        val detector = createDetector(TestClock(), lag = 0)
        try {
            detector.onStart()
            val state = detector.update(listOf(
                sample(CONTROLLER_US, RECEPTION_US, 0),
                sample(CONTROLLER_US + 200_000, RECEPTION_US + 200_000, 100),
                sample(CONTROLLER_US + 100_000, RECEPTION_US + 3_000_000, 100),
                sample(CONTROLLER_US + 1_000_000, RECEPTION_US + 4_000_000, 100).copy(deviceId = "other"),
                sample(CONTROLLER_US + 2_000_000, RECEPTION_US + 5_000_000, 100).copy(accelRangeRaw = 0),
            ))

            assertEquals(MovementPhase.OUTBOUND, state.phase)
            assertEquals(EPOCH_MS + 100, state.timestamp)
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun resetAndCalibrationReanchorTheNextRecording() {
        val clock = TestClock()
        val detector = createDetector(clock, lag = 2)
        try {
            detector.onStart()
            repeat(3) { recording ->
                clock.epochMillis = EPOCH_MS + recording * 10_000L + 5_000
                clock.elapsedUs = RECEPTION_US + recording * 10_000_000L + 5_000_000
                val state = detector.update((0..2).map { index ->
                    sample(
                        index * 100_000L,
                        RECEPTION_US + recording * 10_000_000L + 200_000,
                        if (recording < 2) 100 else 200,
                    )
                })

                assertEquals(MovementPhase.OUTBOUND, state.phase)
                assertEquals(EPOCH_MS + recording * 10_000L, state.timestamp)
                assertEquals(state.timestamp, detector.getRealtimeState().timestamp)
                if (recording == 0) detector.reset()
                if (recording == 1) detector.calibrate()
            }
        } finally {
            detector.onClose()
        }
    }

    private fun createDetector(clock: TestClock, lag: Int = 7) = BMI270HmmPhaseDetector(
        classifierFactory = {
            object : PhaseClassifier {
                // Independent states make the boundary deterministic, isolating timestamp handling.
                override val config = referenceConfig.copy(
                    parent = listOf(0, 1, 2, 3),
                    initial = List(4) { 0.25 },
                    transition = List(4) { List(4) { 0.25 } },
                    prior = List(4) { 0.25 },
                    tau = 1.0,
                    lag = lag,
                )
                override fun predict(features: DoubleArray): DoubleArray =
                    if (features[0] > 0) doubleArrayOf(0.0, 1.0, 0.0, 0.0)
                    else doubleArrayOf(1.0, 0.0, 0.0, 0.0)
                override fun close() = Unit
            }
        },
        calibrationOffsets = DoubleArray(6),
        currentTimeMillis = { clock.epochMillis },
        elapsedRealtimeUs = { clock.elapsedUs },
    )

    private fun sample(controllerUs: Long, receptionUs: Long, value: Int) = ImuData(
        deviceId = "bmi270", controllerTimestampUs = controllerUs, receptionTimestampUs = receptionUs,
        refreshHz = 10, accelRangeRaw = 1, gyroRangeRaw = 1,
        accelX = value.toShort(), accelY = 0, accelZ = 0,
        gyroX = 0, gyroY = 0, gyroZ = 0,
    )

    private class TestClock(
        var epochMillis: Long = EPOCH_MS + 5_000,
        var elapsedUs: Long = RECEPTION_US + 5_000_000,
    )

    private companion object {
        const val EPOCH_MS = 1_700_000_000_000L
        const val RECEPTION_US = 900_000_000L
        const val CONTROLLER_US = 2_000_123L
        val json = Json { ignoreUnknownKeys = true }
        val referenceConfig: HmmModelConfig by lazy {
            val fixture = requireNotNull(BMI270HmmPhaseDetectorTimestampTest::class.java.classLoader
                ?.getResourceAsStream("deadlift_hmm_reference.json")).bufferedReader().use { it.readText() }
            json.decodeFromString<ReferenceConfig>(fixture).config
        }
    }

    @Serializable
    private data class ReferenceConfig(val config: HmmModelConfig)
}
