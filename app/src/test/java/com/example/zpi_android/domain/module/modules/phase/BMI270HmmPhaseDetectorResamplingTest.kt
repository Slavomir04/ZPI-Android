package com.example.zpi_android.domain.module.modules.phase

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.BMI270HmmPhaseDetector
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.HmmModelConfig
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.PhaseClassifier
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class BMI270HmmPhaseDetectorResamplingTest {
    @Test
    fun hundredHzBatchWithSharedReceptionTimeProducesTenHz() {
        val recording = record(listOf((0..30).map { sample(it * 10_000L, it * 10) }.reversed()))

        assertEquals(listOf(0L, 100_000L, 200_000L, 300_000L), recording.timestamps)
        assertChannels(listOf(0, 100, 200, 300), recording.features)
    }

    @Test
    fun fourHzInputInterpolatesAllSixChannelsToTenHz() {
        val recording = record(listOf(listOf(sample(0, 0), sample(250_000, 250), sample(500_000, 500))))

        assertEquals((0..5).map { it * 100_000L }, recording.timestamps)
        assertChannels(listOf(0, 100, 200, 300, 400, 500), recording.features)
    }

    @Test
    fun irregularInputUsesNeighbouringSamplesAndFixedTimeForDerivatives() {
        val recording = record(listOf(listOf(
            sample(0, 0), sample(60_000, 600), sample(140_000, -200), sample(210_000, 500),
        )))

        assertEquals(listOf(0L, 100_000L, 200_000L), recording.timestamps)
        assertChannels(listOf(0, 200, 400), recording.features)
        assertEquals(-2_000.0, recording.features[1][10], 1e-10)
        assertEquals(-2_000.0, recording.features[2][10], 1e-10)
        assertEquals(listOf(210_000L, 210_000L, 210_000L), recording.availableAt)
    }

    @Test
    fun tenHzInputPreservesValuesAndAnchorsGridAtFirstSample() {
        val recording = record(listOf((0..5).map { sample(12_345 + it * 100_000L, it * 17) }))

        assertEquals((0..5).map { 12_345 + it * 100_000L }, recording.timestamps)
        assertChannels((0..5).map { it * 17 }, recording.features)
    }

    @Test
    fun changingInputRateAndBatchBoundariesPreserveAllFeatures() {
        val input = listOf(17_000L, 77_000L, 267_000L, 467_000L, 1_017_000L)
            .map { sample(it, ((it - 17_000) / 1_000).toInt()) }
        val singleBatch = record(listOf(input.reversed()))
        val multipleBatches = record(input.map { listOf(it) } + listOf(emptyList()))

        assertEquals((0..10).map { 17_000 + it * 100_000L }, singleBatch.timestamps)
        assertEquals(singleBatch.timestamps, multipleBatches.timestamps)
        assertChannels((0..10).map { it * 100 }, singleBatch.features)
        singleBatch.features.zip(multipleBatches.features).forEach { (expected, actual) ->
            assertArrayEquals(expected, actual, 0.0)
        }
    }

    @Test
    fun interpolationIgnoresDeviceIdsAndRejectsDuplicatesOldSamplesAndWrongRanges() {
        val recording = record(listOf(
            listOf(sample(0, 0), sample(50_000, 50)),
            listOf(
                sample(50_000, 900),
                sample(49_000, 900),
                sample(100_000, 900).copy(deviceId = "other"),
                sample(150_000, 900).copy(accelRangeRaw = 0),
            ),
            listOf(sample(200_000, 200)),
        ))

        assertEquals(listOf(0L, 100_000L, 200_000L), recording.timestamps)
        assertChannels(listOf(0, 900, 200), recording.features)
    }

    @Test
    fun controllerWrapWithinSharedReceptionBatchKeepsUniformUnwrappedTimestamps() {
        val start = 0x1_0000_0000L - 150_000
        val input = (0..6).map {
            sample((start + it * 50_000L) and 0xFFFF_FFFFL, it * 50)
        }
        val singleBatch = record(listOf(input.reversed()))
        val multipleBatches = record(input.chunked(2).map { it.reversed() })

        assertEquals((0..3).map { start + it * 100_000L }, singleBatch.timestamps)
        assertEquals(singleBatch.timestamps, multipleBatches.timestamps)
        assertChannels(listOf(0, 100, 200, 300), singleBatch.features)
        singleBatch.features.zip(multipleBatches.features).forEach { (expected, actual) ->
            assertArrayEquals(expected, actual, 0.0)
        }
    }

    @Test
    fun resetAndCalibrationClearGridAndUseSuppliedSampleEvenOffGrid() {
        val features = mutableListOf<DoubleArray>()
        val detector = createDetector(features)
        try {
            detector.onStart()
            detector.update(listOf(sample(17_000, 0), sample(77_000, 30)))
            assertEquals(1, features.size)
            detector.calibrate(listOf(sample(77_000, 60)))
            features.clear()
            detector.update(listOf(sample(30_000, 60), sample(80_000, 60), sample(130_000, 60)))
            assertEquals(2, features.size)
            assertArrayEquals(DoubleArray(features.first().size), features.first(), 0.0)
            assertEquals(listOf(30_000L, 130_000L), detector.flush().map { it.sampleTimestampUs })

            detector.reset()
            features.clear()
            detector.update(listOf(sample(5_000, 60), sample(105_000, 60)))
            assertArrayEquals(DoubleArray(features.first().size), features.first(), 0.0)
            assertEquals(listOf(5_000L, 105_000L), detector.flush().map { it.sampleTimestampUs })
        } finally {
            detector.onClose()
        }
    }

    @Test
    fun lowRatePredictionAvailabilityIncludesWaitingForInterpolationEndpoint() {
        val features = mutableListOf<DoubleArray>()
        val detector = createDetector(features, lag = 2)
        try {
            detector.onStart()
            detector.update(listOf(sample(0, 0)))
            detector.update(listOf(sample(550_000, 550)))
            val prediction = requireNotNull(detector.latestPrediction)
            assertEquals(300_000L, prediction.sampleTimestampUs)
            assertEquals(550_000L, prediction.availableAtTimestampUs)
            assertEquals(250_000L, prediction.latencyUs)
            assertEquals(listOf(400_000L, 500_000L), detector.flush().map { it.sampleTimestampUs })
        } finally {
            detector.onClose()
        }
    }

    private data class Recording(
        val features: List<DoubleArray>,
        val timestamps: List<Long>,
        val availableAt: List<Long>,
    )

    private fun record(batches: List<List<ImuData>>): Recording {
        val features = mutableListOf<DoubleArray>()
        val detector = createDetector(features)
        try {
            detector.onStart()
            batches.forEach { detector.update(it) }
            val predictions = detector.flush()
            return Recording(features, predictions.map { it.sampleTimestampUs }, predictions.map { it.availableAtTimestampUs })
        } finally {
            detector.onClose()
        }
    }

    private fun createDetector(observedFeatures: MutableList<DoubleArray>, lag: Int = 100) = BMI270HmmPhaseDetector(
        classifierFactory = {
            object : PhaseClassifier {
                override val config = referenceConfig.copy(lag = lag)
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

    private fun assertChannels(values: List<Int>, features: List<DoubleArray>) {
        assertEquals(values.size, features.size)
        values.zip(features).forEach { (value, row) ->
            assertArrayEquals(doubleArrayOf(
                value.toDouble(), -value.toDouble(), value * 2.0,
                -value * 2.0, value * 3.0, -value * 3.0,
            ), row.copyOfRange(0, 6), 0.0)
        }
    }

    private fun sample(timestampUs: Long, value: Int) = ImuData(
        deviceId = "bmi270", controllerTimestampUs = timestampUs, receptionTimestampUs = 7,
        refreshHz = 100, accelRangeRaw = 1, gyroRangeRaw = 1,
        accelX = value.toShort(), accelY = (-value).toShort(), accelZ = (value * 2).toShort(),
        gyroX = (-value * 2).toShort(), gyroY = (value * 3).toShort(), gyroZ = (-value * 3).toShort(),
    )

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val referenceConfig by lazy {
            val fixture = requireNotNull(BMI270HmmPhaseDetectorResamplingTest::class.java.classLoader
                ?.getResourceAsStream("deadlift_hmm_reference.json")).bufferedReader().use { it.readText() }
            json.decodeFromString<ReferenceConfig>(fixture).config
        }
    }

    @Serializable
    private data class ReferenceConfig(val config: HmmModelConfig)
}
