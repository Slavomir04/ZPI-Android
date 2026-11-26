package com.example.zpi_android.domain.module.modules.phase

import com.example.zpi_android.domain.module.imuSample
import com.example.zpi_android.domain.module.modules.phase.impl.linear.BMI270LinearVerticalPhaseDetector
import com.example.zpi_android.domain.module.modules.phase.impl.linear.BMI270LinearVerticalPhaseDetector.Thresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class BMI270LinearVerticalPhaseDetectorTest {
    @Test
    fun calibrationAveragesSuppliedSamplesAndSurvivesReset() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector(
            Thresholds(outboundDurationMs = 0, returnDurationMs = 0, restDurationMs = 0),
        )
        val initial = module.getState()
        module.calibrate(emptyList())
        assertSame(initial, module.getState())

        module.calibrate(listOf(
            imuSample(controllerTimestampUs = 0, accelZ = 20_480),
            imuSample(controllerTimestampUs = 1_000, accelRangeRaw = 1, accelZ = 14_336),
            imuSample(controllerTimestampUs = 2_000, accelRangeRaw = 4),
        ))

        assertEquals(MovementPhase.REST, module.getState().phase)
        assertEquals(MovementPhase.REST, module.update(listOf(
            imuSample(controllerTimestampUs = 1_000, accelZ = 24_576),
        )).phase)
        assertEquals(MovementPhase.OUTBOUND, module.update(listOf(
            imuSample(controllerTimestampUs = 2_000, accelZ = 28_672),
        )).phase)
        val reset = module.reset()
        module.calibrate(listOf(imuSample(accelRangeRaw = 4)))
        module.calibrate(listOf(imuSample(accelZ = 0)))
        assertSame(reset, module.getState())
        assertEquals(MovementPhase.REST, module.update(listOf(
            imuSample(controllerTimestampUs = 0, accelZ = 24_576),
        )).phase)
    }

    @Test
    fun calibrationRejectsUnrelatedDevicesAndKeepsCalibratedDevicesAcrossReset() {
        val module = immediateModule()
        val left = imuSample(deviceId = "left")
        val right = imuSample(deviceId = "right")
        val foreign = imuSample(deviceId = "foreign")
        assertThrows(IllegalArgumentException::class.java) { module.calibrate(listOf(left, right)) }

        val state = module.update(listOf(left, right))
        assertThrows(IllegalArgumentException::class.java) {
            module.calibrate(listOf(foreign.copy(accelRangeRaw = 4)))
        }
        assertSame(state, module.getState())

        module.calibrate(listOf(left, right))
        val reset = module.reset()
        assertThrows(IllegalArgumentException::class.java) { module.calibrate(listOf(foreign)) }
        assertSame(reset, module.getState())
        module.calibrate(listOf(right))
        assertEquals(MovementPhase.REST, module.getState().phase)
    }

    @Test
    fun calibrationClearsPendingPhaseConfirmation() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector(
            Thresholds(outboundDurationMs = 100, returnDurationMs = 100, restDurationMs = 100),
        )
        module.update(listOf(
            imuSample(controllerTimestampUs = 0),
            imuSample(controllerTimestampUs = 100_000),
            imuSample(controllerTimestampUs = 110_000, accelZ = 24_576),
        ))

        module.calibrate(listOf(imuSample(controllerTimestampUs = 110_000, accelZ = 24_576)))

        assertEquals(MovementPhase.REST, module.update(listOf(
            imuSample(controllerTimestampUs = 160_000, accelZ = 28_672),
            imuSample(controllerTimestampUs = 210_000, accelZ = 28_672),
        )).phase)
        assertEquals(MovementPhase.OUTBOUND, module.update(listOf(
            imuSample(controllerTimestampUs = 260_000, accelZ = 28_672),
        )).phase)
    }

    @Test
    fun startsUnknownAndKeepsStateForEmptyBatch() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector()
        val state = module.getState()

        assertEquals(MovementPhase.UNKNOWN, state.phase)
        assertSame(state, module.update(emptyList()))
    }

    @Test
    fun confirmsRestOnlyAfterTheConfiguredDuration() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector.create()

        assertEquals(MovementPhase.UNKNOWN, module.update(listOf(
            imuSample(controllerTimestampUs = 0),
            imuSample(controllerTimestampUs = 149_999),
        )).phase)
        assertEquals(MovementPhase.REST, module.update(listOf(
            imuSample(controllerTimestampUs = 150_000),
        )).phase)
    }

    @Test
    fun keepsPhaseEntryTimestampWhileAccelerationChangesOrTheNextPhaseIsPending() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector(
            Thresholds(
                outboundDurationMs = 0,
            )
        )
        val outbound = module.update(listOf(imuSample(controllerTimestampUs = 0, accelZ = 24_576)))

        assertEquals(MovementPhase.OUTBOUND, outbound.phase)
        assertSame(outbound, module.update(listOf(
            imuSample(controllerTimestampUs = 10_000, accelZ = 20_480),
            imuSample(controllerTimestampUs = 20_000, accelZ = 8_192),
            imuSample(controllerTimestampUs = 169_999, accelZ = 8_192),
        )))
        assertEquals(outbound.timestamp, module.getState().timestamp)
        assertEquals(MovementPhase.RETURN, module.update(listOf(
            imuSample(controllerTimestampUs = 170_000, accelZ = 8_192),
        )).phase)
    }

    @Test
    fun convertsEveryAccelerometerRangeToGAndSubtractsGravity() {
        for (range in 0..3) {
            val module = immediateModule()
            val rawOneG = 16_384 shr range

            for ((index, accelerationG) in listOf(1.0, 1.5, 0.5).withIndex()) {
                val state = module.update(listOf(imuSample(
                    controllerTimestampUs = index.toLong(),
                    accelRangeRaw = range,
                    accelZ = (rawOneG * accelerationG).toInt(),
                )))

                assertEquals(listOf(MovementPhase.REST, MovementPhase.OUTBOUND, MovementPhase.RETURN)[index], state.phase)
            }
        }
    }

    @Test
    fun usesMagnitudeOfAllAxes() {
        val module = immediateModule()
        val state = module.update(listOf(imuSample(accelX = -12_288, accelZ = 16_384)))

        assertEquals(MovementPhase.OUTBOUND, state.phase)
        assertEquals(state, module.getState())
    }

    @Test
    fun keepsPreviousPhaseBetweenThresholdsAndDetectsRestAtInclusiveBoundary() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector(
            Thresholds(
                outboundAccelerationG = 0.25,
                returnAccelerationG = 0.25,
                restAccelerationG = 0.125,
                outboundDurationMs = 0,
                returnDurationMs = 0,
                restDurationMs = 0,
            )
        )
        val cases = listOf(
            1.25 to MovementPhase.UNKNOWN,
            1.5 to MovementPhase.OUTBOUND,
            1.1875 to MovementPhase.OUTBOUND,
            1.125 to MovementPhase.REST,
            0.75 to MovementPhase.REST,
            0.5 to MovementPhase.RETURN,
            0.8125 to MovementPhase.RETURN,
            0.875 to MovementPhase.REST,
        )

        for ((index, case) in cases.withIndex()) {
            val state = module.update(listOf(imuSample(
                controllerTimestampUs = index.toLong(),
                accelZ = (case.first * 16_384).toInt(),
            )))

            assertEquals(case.second, state.phase)
        }
    }

    @Test
    fun changesPhaseAtEachConfiguredTimeBoundaryUsingReceptionTime() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector(
            Thresholds(
                outboundDurationMs = 20,
                returnDurationMs = 30,
                restDurationMs = 40,
            )
        )
        val cases = listOf(
            Triple(0L, 24_576, MovementPhase.UNKNOWN),
            Triple(19_999L, 24_576, MovementPhase.UNKNOWN),
            Triple(20_000L, 24_576, MovementPhase.OUTBOUND),
            Triple(30_000L, 8_192, MovementPhase.OUTBOUND),
            Triple(59_999L, 8_192, MovementPhase.OUTBOUND),
            Triple(60_000L, 8_192, MovementPhase.RETURN),
            Triple(70_000L, 16_384, MovementPhase.RETURN),
            Triple(109_999L, 16_384, MovementPhase.RETURN),
            Triple(110_000L, 16_384, MovementPhase.REST),
        )

        for ((index, case) in cases.withIndex()) {
            val state = module.update(listOf(imuSample(
                controllerTimestampUs = index.toLong(),
                receptionTimestampUs = case.first,
                accelZ = case.second,
            )))

            assertEquals("Reception time ${case.first}", case.third, state.phase)
        }
    }

    @Test
    fun restartsPendingTransitionAfterConditionIsInterrupted() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector()
        module.update(listOf(imuSample(controllerTimestampUs = 0, accelZ = 24_576)))
        module.update(listOf(imuSample(controllerTimestampUs = 19_000, accelZ = 24_576)))
        module.update(listOf(imuSample(controllerTimestampUs = 20_000)))
        module.update(listOf(imuSample(controllerTimestampUs = 21_000, accelZ = 24_576)))

        assertEquals(MovementPhase.UNKNOWN, module.update(listOf(
            imuSample(controllerTimestampUs = 40_999, accelZ = 24_576),
        )).phase)
        assertEquals(MovementPhase.OUTBOUND, module.update(listOf(
            imuSample(controllerTimestampUs = 41_000, accelZ = 24_576),
        )).phase)
    }

    @Test
    fun restartsTimerWhenPendingPhaseChanges() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector()
        module.update(listOf(imuSample(controllerTimestampUs = 0, accelZ = 24_576)))
        module.update(listOf(imuSample(controllerTimestampUs = 19_000, accelZ = 8_192)))
        module.update(listOf(imuSample(controllerTimestampUs = 20_000, accelZ = 24_576)))

        assertEquals(MovementPhase.UNKNOWN, module.update(listOf(
            imuSample(controllerTimestampUs = 39_999, accelZ = 24_576),
        )).phase)
        assertEquals(MovementPhase.OUTBOUND, module.update(listOf(
            imuSample(controllerTimestampUs = 40_000, accelZ = 24_576),
        )).phase)
    }

    @Test
    fun sortsSamplesByReceptionTimeBeforeProcessingBatch() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector()
        val state = module.update(listOf(
            imuSample(controllerTimestampUs = 3, receptionTimestampUs = 20_000, accelZ = 24_576),
            imuSample(controllerTimestampUs = 1, receptionTimestampUs = 0, accelZ = 24_576),
            imuSample(controllerTimestampUs = 2, receptionTimestampUs = 19_999, accelZ = 24_576),
        ))

        assertEquals(MovementPhase.OUTBOUND, state.phase)
    }

    @Test
    fun duplicateAndOlderSamplesDoNotChangeStateOrAdvancePendingTransition() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector()
        val first = imuSample(controllerTimestampUs = 1_000, accelZ = 24_576)
        val state = module.update(listOf(first))

        assertSame(state, module.update(listOf(
            first,
            first.copy(controllerTimestampUs = 2_000),
            first.copy(controllerTimestampUs = 999, receptionTimestampUs = 999),
            first.copy(receptionTimestampUs = 100_000),
        )))
        assertEquals(MovementPhase.UNKNOWN, module.update(listOf(
            imuSample(controllerTimestampUs = 20_999, accelZ = 24_576),
        )).phase)
        assertEquals(MovementPhase.OUTBOUND, module.update(listOf(
            imuSample(controllerTimestampUs = 21_000, accelZ = 24_576),
        )).phase)
    }

    @Test
    fun ignoresInvalidRangesWithoutConsumingSampleTimestamp() {
        val module = immediateModule()
        val initial = module.getState()
        val sample = imuSample(accelZ = 24_576)

        assertSame(initial, module.update(listOf(sample.copy(accelRangeRaw = -1))))
        assertSame(initial, module.update(listOf(sample.copy(accelRangeRaw = 4))))
        assertEquals(MovementPhase.OUTBOUND, module.update(listOf(sample)).phase)
    }

    @Test
    fun tracksDuplicateHistorySeparatelyForEachDevice() {
        val module = immediateModule()
        val left = imuSample(deviceId = "left", accelZ = 24_576)
        val right = imuSample(deviceId = "right", accelZ = 8_192)

        assertEquals(MovementPhase.OUTBOUND, module.update(listOf(left)).phase)
        assertEquals(MovementPhase.RETURN, module.update(listOf(right)).phase)
        assertEquals(MovementPhase.RETURN, module.update(listOf(left)).phase)
    }

    @Test
    fun resetClearsReadingsSampleHistoryAndPendingTransition() {
        val module: IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector()
        val first = imuSample(controllerTimestampUs = 0, accelZ = 24_576)
        assertEquals(MovementPhase.OUTBOUND, module.update(listOf(
            first,
            imuSample(controllerTimestampUs = 20_000, accelZ = 24_576),
        )).phase)
        module.update(listOf(imuSample(controllerTimestampUs = 30_000, accelZ = 8_192)))

        val state = module.reset()

        assertSame(state, module.getState())
        assertEquals(MovementPhase.UNKNOWN, state.phase)
        assertEquals(MovementPhase.UNKNOWN, module.update(listOf(first)).phase)
        assertEquals(MovementPhase.UNKNOWN, module.update(listOf(
            imuSample(controllerTimestampUs = 19_999, accelZ = 24_576),
        )).phase)
        assertEquals(MovementPhase.OUTBOUND, module.update(listOf(
            imuSample(controllerTimestampUs = 20_000, accelZ = 24_576),
        )).phase)
    }

    @Test
    fun rejectsInvalidThresholdConfiguration() {
        for (value in listOf(-1.0, 0.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) {
                Thresholds(
                    outboundAccelerationG = value
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                Thresholds(
                    returnAccelerationG = value
                )
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            Thresholds(
                restAccelerationG = -0.1
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            Thresholds(
                restAccelerationG = 0.2
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            Thresholds(
                outboundDurationMs = -1
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            Thresholds(
                returnDurationMs = -1
            )
        }
        assertThrows(IllegalArgumentException::class.java) { Thresholds(restDurationMs = -1) }
    }

    private fun immediateModule(): IPhaseDetectorModule = BMI270LinearVerticalPhaseDetector(
        Thresholds(
            outboundDurationMs = 0,
            returnDurationMs = 0,
            restDurationMs = 0,
        )
    )
}
