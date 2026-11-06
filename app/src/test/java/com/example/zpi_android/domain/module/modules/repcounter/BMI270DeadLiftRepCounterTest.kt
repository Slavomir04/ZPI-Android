package com.example.zpi_android.domain.module.modules.repcounter

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.imuSample
import com.example.zpi_android.domain.module.modules.repcounter.impl.BMI270DeadLiftRepCounter
import com.example.zpi_android.domain.module.modules.repcounter.impl.DeadLiftRepCounterThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class BMI270DeadLiftRepCounterTest {
    @Test
    fun startsAtZeroAndKeepsStateForEmptyBatches() {
        val module: IRepCounter = BMI270DeadLiftRepCounter()

        assertEquals(RepCounterState(), module.getState())
        assertSame(module.getState(), module.update(emptyList()))
    }

    @Test
    fun countsOnlyAfterTheFullCycleAndFinalRest() {
        val module = BMI270DeadLiftRepCounter()
        val samples = repetition()

        assertEquals(0, module.update(samples.dropLast(1)).count)
        assertEquals(1, module.update(samples.takeLast(1)).count)
        assertEquals(1, module.update(listOf(sample(1_300), sample(1_500))).count)
    }

    @Test
    fun processesEverySampleInOrderAndCountsConsecutiveRepetitions() {
        val module = BMI270DeadLiftRepCounter()
        val samples = repetition() + repetition(startMs = 1_200) + repetition(startMs = 2_400)

        assertEquals(3, module.update(samples.reversed()).count)
        assertEquals(3, module.update(samples).count)
    }

    @Test
    fun doesNotCountOnlyLiftingOrAPauseAtTheTop() {
        val module = BMI270DeadLiftRepCounter()
        val lifting = repetition().take(6) + listOf(sample(600), sample(1_000))

        assertEquals(0, module.update(lifting).count)
        assertEquals(1, module.update(listOf(
            sample(1_100, 8_192), sample(1_150, 8_192),
            sample(1_300, 24_576), sample(1_350, 24_576),
            sample(1_400), sample(1_600),
        )).count)
    }

    @Test
    fun rejectsShortSpikesInEachAccelerationPhase() {
        for (missingConfirmationMs in listOf(350L, 550L, 850L)) {
            val module = BMI270DeadLiftRepCounter()
            val samples = repetition().filter {
                it.receptionTimestampUs != missingConfirmationMs * 1000
            }

            assertEquals("Phase at $missingConfirmationMs ms", 0, module.update(samples).count)
        }
    }

    @Test
    fun requiresTheConfiguredRestDurationAndRestBeforeStarting() {
        val module = BMI270DeadLiftRepCounter()
        val samples = repetition()
        module.update(samples.dropLast(1))

        assertEquals(0, module.update(listOf(sample(1_099))).count)
        assertEquals(1, module.update(listOf(sample(1_100))).count)
        assertEquals(0, BMI270DeadLiftRepCounter().update(samples.drop(2)).count)
    }

    @Test
    fun convertsEveryRangeAndMountingAxisToTheSameAccelerationInG() {
        for (range in 0..3) {
            for (axis in 0..2) {
                for (direction in listOf(-1, 1)) {
                    val samples = repetition().map { sample ->
                        val raw = direction * (sample.accelZ.toInt() shr range)
                        sample.copy(
                            accelRangeRaw = range,
                            accelX = (if (axis == 0) raw else 0).toShort(),
                            accelY = (if (axis == 1) raw else 0).toShort(),
                            accelZ = (if (axis == 2) raw else 0).toShort(),
                        )
                    }

                    assertEquals(1, BMI270DeadLiftRepCounter().update(samples).count)
                }
            }
        }
    }

    @Test
    fun usesConfiguredAccelerationAndTimeThresholds() {
        val samples = repetition().map {
            it.copy(accelZ = when (it.accelZ.toInt()) {
                24_576 -> 20_480
                8_192 -> 12_288
                else -> it.accelZ.toInt()
            }.toShort())
        }

        assertEquals(0, BMI270DeadLiftRepCounter(DeadLiftRepCounterThresholds(
            accelerationThresholdG = 0.3,
        )).update(samples).count)
        assertEquals(1, BMI270DeadLiftRepCounter(DeadLiftRepCounterThresholds(
            accelerationThresholdG = 0.2,
        )).update(samples).count)
        assertEquals(0, BMI270DeadLiftRepCounter(DeadLiftRepCounterThresholds(
            phaseDurationMs = 100,
        )).update(samples).count)
        assertEquals(1, BMI270DeadLiftRepCounter(DeadLiftRepCounterThresholds(
            phaseDurationMs = 0, restDurationMs = 0,
        )).update(listOf(
            sample(0), sample(1, 24_576), sample(2, 8_192), sample(3, 24_576), sample(4),
        )).count)
    }

    @Test
    fun doesNotUseRepeatedControllerSamplesToConfirmAPhase() {
        val samples = repetition().map {
            if (it.receptionTimestampUs == 350_000L) it.copy(controllerTimestampUs = 300_000) else it
        }

        assertEquals(0, BMI270DeadLiftRepCounter().update(samples).count)
    }

    @Test
    fun discardsAnUnfinishedRepetitionAfterMissingOrInvalidData() {
        val invalidSamples = listOf(
            sample(700).copy(accelRangeRaw = -1),
            sample(700).copy(accelRangeRaw = 4),
            sample(700).copy(accelX = Short.MAX_VALUE),
            sample(700).copy(accelZ = Short.MIN_VALUE),
        )
        for (invalid in invalidSamples) {
            val module = BMI270DeadLiftRepCounter()
            assertEquals(0, module.update(repetition() + invalid).count)
            assertEquals(1, module.update(repetition(startMs = 1_200)).count)
        }

        val module = BMI270DeadLiftRepCounter()
        module.update(repetition())
        val interrupted = repetition(startMs = 1_200).map {
            if (it.receptionTimestampUs >= 2_000_000) it.copy(
                receptionTimestampUs = it.receptionTimestampUs + 1_000_000,
                controllerTimestampUs = it.controllerTimestampUs + 1_000_000,
            ) else it
        }
        assertEquals(1, module.update(interrupted).count)
        assertEquals(2, module.update(repetition(startMs = 4_000)).count)
    }

    @Test
    fun doesNotMixSamplesFromDifferentDevices() {
        val module = BMI270DeadLiftRepCounter()
        module.update(listOf(sample(0), sample(200)))
        val otherDevice = repetition().drop(2).map { it.copy(deviceId = "other") }

        assertEquals(0, module.update(otherDevice).count)
        assertEquals(1, module.update(repetition(startMs = 1_200)).count)
    }

    @Test
    fun resetAndZeroClearTheCountUnfinishedCycleAndSelectedDevice() {
        for (zeroOnly in listOf(false, true)) {
            val module = BMI270DeadLiftRepCounter()
            module.update(repetition())
            module.update(repetition(startMs = 1_200).take(6))

            if (zeroOnly) module.setZeroRepCounter() else module.reset()

            assertEquals(RepCounterState(), module.getState())
            assertEquals(0, module.update(repetition(startMs = 1_200).drop(6)).count)
            val newDevice = repetition().map { it.copy(deviceId = "other") }
            module.reset()
            assertEquals(1, module.update(newDevice).count)
        }
    }
}

private fun sample(timestampMs: Long, accelZ: Int = 16_384): ImuData = imuSample(
    controllerTimestampUs = timestampMs * 1000,
    accelZ = accelZ,
)

private fun repetition(startMs: Long = 0): List<ImuData> = listOf(
    0L to 16_384, 200L to 16_384,
    300L to 24_576, 350L to 24_576,
    500L to 8_192, 550L to 8_192,
    800L to 24_576, 850L to 24_576,
    900L to 16_384, 1_100L to 16_384,
).map { (timestampMs, acceleration) -> sample(startMs + timestampMs, acceleration) }
