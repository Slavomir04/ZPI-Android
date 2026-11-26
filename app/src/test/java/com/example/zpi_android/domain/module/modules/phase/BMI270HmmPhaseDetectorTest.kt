package com.example.zpi_android.domain.module.modules.phase

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.ImuLowPassFilter
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.BMI270HmmPhaseDetector
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuPhaseFeatures
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuPhasePreprocessor
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.HmmModelConfig
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.PhaseClassifier
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import kotlin.math.abs

class BMI270HmmPhaseDetectorTest {
    @Test
    fun interfaceCalibrationUsesSuppliedSamplesRegardlessOfDeviceIdAndClearsHmmHistory() {
        val observedFeatures = mutableListOf<DoubleArray>()
        val detector = BMI270HmmPhaseDetector(
            classifierFactory = {
                object : PhaseClassifier {
                    override val config = reference.config
                    override fun predict(features: DoubleArray): DoubleArray {
                        observedFeatures.add(features.copyOf())
                        return reference.posteriors.first().toDoubleArray()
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
    fun tenHzRecordingMatchesPythonHmmIncludingRealtimeAndPendingPhases() {
        val hash = MessageDigest.getInstance("SHA-256").digest(modelBytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals(reference.modelSha256, hash)
        withDetector { detector ->
            for ((index, sample) in samples.withIndex()) {
                val state = detector.update(listOf(sample))
                assertEquals("sample $index", reference.phases[index].phase(), state.phase)
                assertEquals("realtime $index", reference.realtimePhases[index].phase(), detector.getRealtimeState().phase)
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
            assertEquals(reference.tail.map { it.phase() }, tail.map { it.phase })
            assertEquals(samples.takeLast(detector.lag).map { it.controllerTimestampUs }, tail.map { it.sampleTimestampUs })
            assertTrue(tail.all { it.availableAtTimestampUs == samples.last().controllerTimestampUs })
            assertTrue(detector.flush().isEmpty())
            assertThrows(IllegalStateException::class.java) { detector.update(listOf(samples.first())) }
        }
    }

    @Test
    fun all180FeaturesMatchPythonAtWindowAndLagBoundaries() {
        val processor = ImuPhasePreprocessor(reference.config, reference.calibrationOffsets.toDoubleArray())
        val features = ImuPhaseFeatures(reference.config)
        val checkpoints = reference.featureCheckpoints.associateBy { it.index }
        for ((index, sample) in rawSamples.withIndex()) {
            val actual = features.push(processor.update(sample, sample.controllerTimestampUs))
            assertEquals(180, actual.size)
            val expected = checkpoints[index]?.values ?: continue
            for (feature in actual.indices) {
                assertEquals("sample $index, feature ${reference.config.featureNames[feature]}",
                    expected[feature], actual[feature], maxOf(1e-8, abs(expected[feature]) * 1e-10))
            }
        }
    }

    @Test
    fun batchesKeepMemoryAndResetReplaysTheSameRecording() {
        withDetector { detector ->
            repeat(2) {
                detector.reset()
                var processed = 0
                for (batch in samples.chunked(17)) {
                    processed += batch.size
                    assertEquals(reference.phases[processed - 1].phase(), detector.update(batch.reversed()).phase)
                }
                assertEquals(reference.tail.map { it.phase() }, detector.flush().map { it.phase })
            }
        }
    }

    @Test
    fun duplicatesOlderSamplesAndWrongRangesDoNotAdvanceThePipeline() {
        withDetector { detector ->
            for ((index, sample) in samples.withIndex()) {
                val state = detector.update(listOf(sample))
                assertEquals(reference.phases[index].phase(), state.phase)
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
                assertEquals("sample $index", reference.phases[index].phase(), detector.update(listOf(shifted)).phase)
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
        withDetector(DoubleArray(6)) { detector ->
            val calibration = reference.calibrationSamples.mapIndexed { index, values ->
                (listOf(index.toLong()) + values).sample()
            }
            detector.calibrate(calibration)
            repeat(2) {
                detector.reset()
                for ((index, sample) in samples.withIndex()) {
                    assertEquals(reference.phases[index].phase(), detector.update(listOf(sample)).phase)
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
                assertEquals(reference.phases[index].phase(), detector.update(listOf(sample)).phase)
            }
            detector.onClose()
            detector.onClose()
            assertThrows(IllegalStateException::class.java) { detector.update(emptyList()) }
            detector.onStart()
            assertEquals(reference.phases[0].phase(), detector.update(listOf(samples.first())).phase)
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

    private fun withDetector(
        offsets: DoubleArray = reference.calibrationOffsets.toDoubleArray(),
        block: (BMI270HmmPhaseDetector) -> Unit,
    ) {
        val detector = createDetector(offsets)
        try {
            detector.onStart()
            block(detector)
        } finally {
            detector.onClose()
        }
    }

    private fun createDetector(offsets: DoubleArray = reference.calibrationOffsets.toDoubleArray()) =
        BMI270HmmPhaseDetector(
            classifierFactory = { RecordedClassifier() }, calibrationOffsets = offsets,
            elapsedRealtimeUs = { 0L },
        )

    private class RecordedClassifier : PhaseClassifier {
        override val config: HmmModelConfig get() = reference.config

        override fun predict(features: DoubleArray): DoubleArray {
            // Replay the recorded posteriors on a 10 Hz grid; Python feature parity is tested separately.
            val index = reference.baseFeatures.indexOfFirst { expected ->
                (0 until 6).all { channel ->
                    abs(expected[channel] - features[channel]) <= maxOf(1e-8, abs(expected[channel]) * 1e-10)
                }
            }
            check(index >= 0) { "Sensor channels do not match the Python reference" }
            return reference.posteriors[index].toDoubleArray()
        }

        override fun close() = Unit
    }

    private fun List<Long>.sample() = ImuData(
        deviceId = "bmi270", controllerTimestampUs = this[0], receptionTimestampUs = this[0],
        refreshHz = 10, accelRangeRaw = 1, gyroRangeRaw = 1,
        accelX = this[1].toShort(), accelY = this[2].toShort(), accelZ = this[3].toShort(),
        gyroX = this[4].toShort(), gyroY = this[5].toShort(), gyroZ = this[6].toShort(),
    )

    private fun Int.phase() = when (this) {
        0 -> MovementPhase.REST
        1 -> MovementPhase.OUTBOUND
        2 -> MovementPhase.RETURN
        else -> error("Invalid reference phase")
    }

    private val rawSamples by lazy { ImuLowPassFilter()(reference.samples.map { it.sample() }) }

    private val samples by lazy {
        val start = rawSamples.first().controllerTimestampUs
        rawSamples.mapIndexed { index, sample ->
            sample.copy(controllerTimestampUs = start + index * 100_000L, receptionTimestampUs = start + index * 100_000L)
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val modelBytes = resource(BMI270HmmPhaseDetector.MODEL_ASSET)
        val reference = json.decodeFromString<Reference>(
            resource("deadlift_hmm_reference.json").toString(Charsets.UTF_8),
        )

        fun resource(name: String): ByteArray = requireNotNull(
            BMI270HmmPhaseDetectorTest::class.java.classLoader?.getResourceAsStream(name),
        ).use { it.readBytes() }
    }

    @Serializable
    private data class Reference(
        val config: HmmModelConfig,
        @SerialName("model_sha256") val modelSha256: String,
        @SerialName("calibration_offsets") val calibrationOffsets: List<Double>,
        @SerialName("calibration_samples") val calibrationSamples: List<List<Long>>,
        val samples: List<List<Long>>,
        val phases: List<Int>,
        @SerialName("realtime_phases") val realtimePhases: List<Int>,
        @SerialName("base_features") val baseFeatures: List<List<Double>>,
        val posteriors: List<List<Double>>,
        val tail: List<Int>,
        @SerialName("feature_checkpoints") val featureCheckpoints: List<FeatureCheckpoint>,
    )

    @Serializable
    private data class FeatureCheckpoint(val index: Int, val values: List<Double>)
}
