package com.example.zpi_android.domain.module.modules.phase

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.AccNormMode
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.BMI270HmmPhaseDetector
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.FeatureOperation
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.HmmModelConfig
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuChannel
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuFeature
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuPhaseFeatures
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuPhasePreprocessor
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.PhaseClassifier
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.SparseTransition
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class BMI270HmmPhaseDetectorTest {
    @Test
    fun interfaceCalibrationUsesSuppliedSamplesRegardlessOfDeviceIdAndClearsHmmHistory() {
        val observedFeatures = mutableListOf<DoubleArray>()
        val detector = BMI270HmmPhaseDetector(
            classifierFactory = {
                object : PhaseClassifier {
                    override val config = testHsmmConfig()
                    override fun predict(features: DoubleArray): DoubleArray {
                        observedFeatures.add(features.copyOf())
                        return doubleArrayOf(1.0, 0.0, 0.0, 0.0)
                    }
                    override fun close() = Unit
                }
            },
            calibrationOffsets = DoubleArray(6),
            elapsedRealtimeUs = { 0L },
        )
        val module: IPhaseDetectorModule = detector
        try {
            detector.onStart()
            val sample = samples.first()
            repeat(detector.lag + 1) { index ->
                module.update(listOf(sample.copy(
                    controllerTimestampUs = index * 100_000L,
                    receptionTimestampUs = index * 100_000L,
                    accelX = Short.MAX_VALUE,
                )))
            }
            val prediction = requireNotNull(detector.latestPrediction)
            val incompatible = sample.copy(accelRangeRaw = (sample.accelRangeRaw + 1) % 4)
            module.calibrate(emptyList())
            module.calibrate(listOf(incompatible))
            module.calibrate(listOf(sample, incompatible))
            module.calibrate(listOf(incompatible.copy(deviceId = "other")))
            assertSame(prediction, detector.latestPrediction)

            module.calibrate(listOf(
                sample.copy(deviceId = "first", accelX = 128),
                sample.copy(deviceId = "second", accelX = -128),
            ))

            assertEquals(MovementPhase.REST, module.getState().phase)
            assertEquals(null, detector.latestPrediction)
            val sizeBeforeUpdate = observedFeatures.size
            module.update(listOf(sample.copy(
                accelX = 0,
                controllerTimestampUs = (detector.lag + 1) * 100_000L,
                receptionTimestampUs = (detector.lag + 1) * 100_000L,
            )))
            assertEquals(sizeBeforeUpdate + 1, observedFeatures.size)
            assertTrue(observedFeatures.last().all { abs(it) < 1e-10 })
            assertEquals(null, detector.latestPrediction)
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun aToldRestAtTheStartKeepsTheNextMovementAnOutboundOne() {
        val restAtTheTop = doubleArrayOf(0.05, 0.03, 0.9, 0.02)
        val pull = doubleArrayOf(0.02, 0.01, 0.02, 0.95)
        assertEquals(listOf(MovementPhase.REST), phasesAfterAStillStop(null, restAtTheTop, pull))
        assertEquals(
            listOf(MovementPhase.REST, MovementPhase.OUTBOUND, MovementPhase.REST),
            phasesAfterAStillStop(RestPosition.START, restAtTheTop, pull),
        )
    }

    @Test
    fun aToldRestAtTheEndKeepsTheNextMovementAReturn() {
        val restOnTheFloor = doubleArrayOf(0.9, 0.02, 0.05, 0.03)
        val lowering = doubleArrayOf(0.02, 0.95, 0.02, 0.01)
        assertEquals(
            listOf(MovementPhase.REST, MovementPhase.RETURN, MovementPhase.REST),
            phasesAfterAStillStop(RestPosition.END, restOnTheFloor, lowering),
        )
    }

    /**
     * Phases of a recording in which the classifier sees [stillStop] for a long time and then [movement], while the
     * detector is told [told] until the movement starts. The model follows the order of the deadlift model: rest on
     * the floor (0), pull (3), rest at the top (2), lowering (1), and like it does not pass through a phase at once.
     */
    private fun phasesAfterAStillStop(told: RestPosition?, stillStop: DoubleArray, movement: DoubleArray): List<MovementPhase> {
        var step = 0
        val detector = BMI270HmmPhaseDetector(
            classifierFactory = {
                object : PhaseClassifier {
                    override val config = orderedHsmmConfig()
                    override fun predict(features: DoubleArray): DoubleArray =
                        (if (step++ in 40 until 46) movement else stillStop).copyOf()
                    override fun close() = Unit
                }
            },
            calibrationOffsets = DoubleArray(6),
            elapsedRealtimeUs = { 0L },
        )
        val phases = mutableListOf<MovementPhase>()
        try {
            detector.onStart()
            detector.setRestingAt(told)
            for (index in 0 until 70) {
                if (index == 40) detector.setRestingAt(null)
                val timestampUs = index * 100_000L
                val sample = sample(timestampUs, 0)
                val phase = detector.update(listOf(sample)).phase
                if (phases.lastOrNull() != phase) phases += phase
            }
        } finally {
            detector.onClose()
        }
        return phases
    }

    /** Every phase lasts at least [statesPerPhase] steps and is followed by the next one in the deadlift. */
    private fun orderedHsmmConfig(statesPerPhase: Int = 4): HmmModelConfig {
        val next = mapOf(0 to 3, 3 to 2, 2 to 1, 1 to 0)
        val states = HmmModelConfig.PHASE_COUNT * statesPerPhase
        val rows = (0 until states).map { state ->
            if (state % statesPerPhase < statesPerPhase - 1) {
                listOf(state + 1 to 1.0)
            } else {
                listOf(state to 0.9, next.getValue(state / statesPerPhase) * statesPerPhase to 0.1)
            }
        }
        return testHsmmConfig().copy(
            initial = List(states) { 1.0 / states },
            sparseTransition = SparseTransition(
                rowOffsets = rows.runningFold(0) { offset, row -> offset + row.size },
                targets = rows.flatten().map { it.first },
                probabilities = rows.flatten().map { it.second },
            ),
        )
    }

    @Test
    fun tenHzRecordingEmitsRealtimeDelayedAndPendingPhases() {
        withDetector { detector ->
            for ((index, sample) in samples.withIndex()) {
                val state = detector.update(listOf(sample))
                assertEquals("sample $index", expectedPhase(index - detector.lag), state.phase)
                assertEquals("realtime $index", expectedPhase(index), detector.getRealtimeState().phase)
                assertSame(state, detector.update(emptyList()))
                if (index < detector.lag) {
                    assertEquals(null, detector.latestPrediction)
                } else {
                    val prediction = requireNotNull(detector.latestPrediction)
                    assertEquals(samples[index - detector.lag].controllerTimestampUs, prediction.sampleTimestampUs)
                    assertEquals(sample.controllerTimestampUs, prediction.availableAtTimestampUs)
                }
            }
            val tail = detector.flush()
            assertEquals((samples.size - detector.lag until samples.size).map(::expectedPhase), tail.map { it.phase })
            assertEquals(samples.takeLast(detector.lag).map { it.controllerTimestampUs }, tail.map { it.sampleTimestampUs })
            assertTrue(tail.all { it.availableAtTimestampUs == samples.last().controllerTimestampUs })
            assertTrue(detector.flush().isEmpty())
            assertThrows(IllegalStateException::class.java) { detector.update(listOf(samples.first())) }
        }
    }

    @Test
    fun eachFeatureUsesItsOwnChannelOperationAndWindow() {
        val features = ImuPhaseFeatures(listOf(
            ImuFeature(ImuChannel.AZ, FeatureOperation.STD, 5),
            ImuFeature(ImuChannel.AX, FeatureOperation.LAG, 5),
            ImuFeature(ImuChannel.AY, FeatureOperation.MAX, 2),
            ImuFeature(ImuChannel.AZ, FeatureOperation.MEAN, 2),
            ImuFeature(ImuChannel.AX, FeatureOperation.VALUE),
            ImuFeature(ImuChannel.AZ, FeatureOperation.MIN, 3),
            ImuFeature(ImuChannel.AZ, FeatureOperation.STD, 2),
        ))
        val outputs = listOf(0.0, 1.0, 2.0, 3.0, 4.0, 7.0).mapIndexed { index, az ->
            features.push(DoubleArray(ImuChannel.entries.size).also { sample ->
                sample[ImuChannel.AX.ordinal] = 10.0 + index * 10
                sample[ImuChannel.AY.ordinal] = -index.toDouble()
                sample[ImuChannel.AZ.ordinal] = az
            })
        }

        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.0, 0.0, 10.0, 0.0, 0.0), outputs.first(), 1e-10)
        assertArrayEquals(doubleArrayOf(sqrt(4.24), 10.0, -4.0, 5.5, 60.0, 3.0, 1.5), outputs.last(), 1e-10)
    }

    @Test
    fun rejectsMetadataFromOutsideTheCurrentFormat() {
        val config = testHsmmConfig()
        config.validate()
        assertThrows(IllegalArgumentException::class.java) {
            config.copy(formatVersion = config.formatVersion - 1).validate()
        }
    }

    @Test
    fun rejectsWindowlessStatisticalFeatures() {
        val config = testHsmmConfig().copy(features = listOf(ImuFeature(ImuChannel.AZ, FeatureOperation.STD)))
        assertThrows(IllegalArgumentException::class.java) { config.validate() }
    }

    @Test
    fun preprocessingUsesRequestedNormAndAySettings() {
        val preprocessing = testHsmmConfig().preprocessing.copy(
            accNormMode = AccNormMode.GRAVITY_RELATIVE, ayDiffPerSecond = true, ayCenterWindow = 11, ayStdWindow = 5,
        )
        val processor = ImuPhasePreprocessor(preprocessing, doubleArrayOf(0.0, 6.0, 0.0, 1.0, 2.0, 3.0))
        val features = ImuPhaseFeatures(listOf(
            ImuChannel.AX, ImuChannel.AY, ImuChannel.AZ, ImuChannel.LINEAR_ACC, ImuChannel.ACC_NORM,
            ImuChannel.GYRO_NORM, ImuChannel.AY_CENTERED, ImuChannel.AY_DIFF, ImuChannel.AY_STD,
        ).map { ImuFeature(it, FeatureOperation.VALUE) })
        val first = processor.update(doubleArrayOf(0.0, 10.0, 0.0, 1.0, 2.0, 3.0), 0)
        val second = processor.update(doubleArrayOf(0.0, 18.0, 0.0, 4.0, 6.0, 3.0), 100_000)
        assertArrayEquals(doubleArrayOf(0.0, 4.0, 0.0, 4.0, 4.0, 0.0, 0.0, 0.0, 0.0), features.push(first), 1e-10)
        assertArrayEquals(doubleArrayOf(0.0, 10.0, 0.0, 10.0, 10.0, 3.75, 3.0, 60.0, 3.0), features.push(second), 1e-10)
    }

    @Test
    fun batchesKeepMemoryAndResetReplaysTheSameRecording() {
        withDetector { detector ->
            repeat(2) {
                detector.reset()
                var processed = 0
                for (batch in samples.chunked(17)) {
                    processed += batch.size
                    assertEquals(expectedPhase(processed - 1 - detector.lag), detector.update(batch.reversed()).phase)
                }
                assertEquals((samples.size - detector.lag until samples.size).map(::expectedPhase), detector.flush().map { it.phase })
            }
        }
    }

    @Test
    fun duplicatesOlderSamplesAndWrongRangesDoNotAdvanceThePipeline() {
        withDetector { detector ->
            for ((index, sample) in samples.withIndex()) {
                val state = detector.update(listOf(sample))
                assertEquals(expectedPhase(index - detector.lag), state.phase)
                assertSame(state, detector.update(listOf(
                    sample,
                    sample.copy(receptionTimestampUs = sample.receptionTimestampUs + 1),
                    sample.copy(controllerTimestampUs = sample.controllerTimestampUs - 1),
                    sample.copy(deviceId = "other-device", accelX = Short.MAX_VALUE),
                    sample.copy(accelRangeRaw = 0, controllerTimestampUs = sample.controllerTimestampUs + 1),
                )))
            }
        }
    }

    @Test
    fun controllerWrapAndSharedReceptionTimesPreservePredictionsAndLatency() {
        val shift = 0x1_0000_0000L - samples.first().controllerTimestampUs - 1_000_000
        var wrapped = false
        var previousPredictionTimestamp = Long.MIN_VALUE
        withDetector { detector ->
            for ((index, sample) in samples.withIndex()) {
                val controller = (sample.controllerTimestampUs + shift) and 0xFFFF_FFFFL
                if (controller < 1_000_000) wrapped = true
                val shifted = sample.copy(controllerTimestampUs = controller, receptionTimestampUs = 1L)
                assertEquals("sample $index", expectedPhase(index - detector.lag), detector.update(listOf(shifted)).phase)
                if (index >= detector.lag) {
                    val prediction = requireNotNull(detector.latestPrediction)
                    assertTrue(prediction.sampleTimestampUs > previousPredictionTimestamp)
                    assertEquals(sample.controllerTimestampUs - samples[index - detector.lag].controllerTimestampUs,
                        prediction.latencyUs)
                    previousPredictionTimestamp = prediction.sampleTimestampUs
                }
            }
        }
        assertTrue(wrapped)
    }

    @Test
    fun calibrationUsesRawMeansAndSurvivesReset() {
        withDetector { detector ->
            detector.calibrate(listOf(sample(0, 128), sample(100_000, 384)))
            repeat(2) {
                detector.reset()
                for ((index, sample) in samples.withIndex()) {
                    val calibratedSample = sample.copy(accelX = (sample.accelX + 256).toShort())
                    assertEquals(expectedPhase(index - detector.lag), detector.update(listOf(calibratedSample)).phase)
                }
            }
        }
    }

    @Test
    fun ignoresIncompatibleCalibrationBeforeStartingModel() {
        val detector = createDetector()
        try {
            val sample = samples.first()
            detector.calibrate(listOf(sample.copy(
                deviceId = "other",
                accelRangeRaw = (sample.accelRangeRaw + 1) % 4,
            )))

            detector.onStart()
            detector.update(listOf(sample))
            assertEquals(1, detector.flush().size)
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun lifecycleReleasesNativeResourcesAndRepeatedStartKeepsMemory() {
        val detector = createDetector()
        try {
            assertThrows(IllegalStateException::class.java) { detector.update(emptyList()) }
            detector.onClose()
            detector.onStart()
            for ((index, sample) in samples.take(40).withIndex()) {
                detector.onStart()
                assertEquals(expectedPhase(index - detector.lag), detector.update(listOf(sample)).phase)
            }
            detector.onClose()
            detector.onClose()
            assertThrows(IllegalStateException::class.java) { detector.update(emptyList()) }
            detector.onStart()
            assertEquals(MovementPhase.REST, detector.update(listOf(samples.first())).phase)
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun shortRecordingsFlushEveryPendingSampleAndEmptyOnesHaveNoTail() {
        withDetector { detector ->
            assertTrue(detector.flush().isEmpty())
            detector.reset()
            detector.update(samples.take(3))
            assertEquals(samples.take(3).map { it.controllerTimestampUs }, detector.flush().map { it.sampleTimestampUs })
        }
    }

    private fun withDetector(block: (BMI270HmmPhaseDetector) -> Unit) {
        val detector = createDetector()
        try {
            detector.onStart()
            block(detector)
        } finally {
            detector.onClose()
        }
    }

    private fun createDetector() =
        BMI270HmmPhaseDetector(
            classifierFactory = { TestClassifier() }, calibrationOffsets = DoubleArray(6),
            elapsedRealtimeUs = { 0L },
        )

    private class TestClassifier : PhaseClassifier {
        override val config = testHsmmConfig()

        override fun predict(features: DoubleArray): DoubleArray = when {
            features[0] > 50 -> doubleArrayOf(0.0, 0.0, 0.0, 1.0)
            features[0] < -50 -> doubleArrayOf(0.0, 1.0, 0.0, 0.0)
            else -> doubleArrayOf(1.0, 0.0, 0.0, 0.0)
        }

        override fun close() = Unit
    }

    private fun sample(timestampUs: Long, value: Int) = ImuData(
        deviceId = "bmi270", controllerTimestampUs = timestampUs, receptionTimestampUs = timestampUs,
        refreshHz = 10, accelRangeRaw = 1, gyroRangeRaw = 1,
        accelX = value.toShort(), accelY = 0, accelZ = 0,
        gyroX = 0, gyroY = 0, gyroZ = 0,
    )

    private fun expectedPhase(index: Int) = when (index) {
        in 8..19 -> MovementPhase.OUTBOUND
        in 26..37 -> MovementPhase.RETURN
        else -> MovementPhase.REST
    }

    private val samples = List(48) { index ->
        val value = when (expectedPhase(index)) {
            MovementPhase.OUTBOUND -> 100
            MovementPhase.RETURN -> -100
            else -> 0
        }
        sample(index * 100_000L, value)
    }
}
