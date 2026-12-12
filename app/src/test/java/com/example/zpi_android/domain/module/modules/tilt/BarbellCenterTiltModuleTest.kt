package com.example.zpi_android.domain.module.modules.tilt

import com.example.zpi_android.domain.module.imuSample
import com.example.zpi_android.domain.module.modules.tilt.impl.BarbellCenterTiltModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BarbellCenterTiltModuleTest {
    @Test
    fun unassignedModuleHasNoReadingsAndRejectsCalibrationSamples() {
        val module: IBarbelTiltCenter = BarbellCenterTiltModule.create()

        assertEquals(BarbellCenterTiltState(), module.getState())
        assertEquals(BarbellCenterTiltState(), module.update(listOf(imuSample())))
        module.calibrate(emptyList())
        assertThrows(IllegalArgumentException::class.java) { module.calibrate(listOf(imuSample())) }
        assertEquals(BarbellCenterTiltState(), module.getState())
    }

    @Test
    fun integratesAssignedSamplesInOrderAndRejectsOlderSamples() {
        val module: IBarbelTiltCenter = BarbellCenterTiltModule(TiltSensorConfiguration("center"))
        val turning = imuSample("center", controllerTimestampUs = 11_000, accelZ = 20_000, gyroY = -3_277)
        val newest = turning.copy(controllerTimestampUs = 21_000, receptionTimestampUs = 31_000)

        val state = module.update(listOf(
            newest,
            imuSample("other", accelX = -30_000, accelZ = 0),
            imuSample("center"),
            turning,
        )).center

        assertEquals(2.0, requireNotNull(state.tiltDegrees), 0.001)
        assertEquals(newest.receptionTimestampUs, state.lastUpdatedAtUs)
        assertEquals(state, module.getState().center)
        assertEquals(state, module.update(listOf(turning)).center)
    }

    @Test
    fun integratesAcrossClockWrapAndCorrectsTowardsGravity() {
        val module = BarbellCenterTiltModule(TiltSensorConfiguration("sensor", ImuAxis.Z, invertDirection = true))
        val beforeWrap = imuSample(
            controllerTimestampUs = 0xFFFF_FFFFL - 4_999,
            receptionTimestampUs = 20_000,
            accelY = 16_384,
            accelZ = 0,
        )
        val afterWrap = beforeWrap.copy(controllerTimestampUs = 5_000, accelZ = 8_192, gyroX = 3_277)
        val tilted = module.update(listOf(afterWrap, beforeWrap)).center

        assertEquals(1.0, requireNotNull(tilted.tiltDegrees), 0.001)
        assertEquals(afterWrap.receptionTimestampUs, tilted.lastUpdatedAtUs)

        val atRest = beforeWrap.copy(controllerTimestampUs = 15_000, receptionTimestampUs = 30_000)
        val corrected = module.update(listOf(atRest)).center

        assertEquals(0.98, requireNotNull(corrected.tiltDegrees), 0.001)
        assertEquals(atRest.receptionTimestampUs, corrected.lastUpdatedAtUs)
    }

    @Test
    fun respectsLongitudinalAxisAndInvertedMountingDirection() {
        val samples = mapOf(
            ImuAxis.X to imuSample(accelX = 11_585, accelZ = 11_585),
            ImuAxis.Y to imuSample(accelY = 11_585, accelZ = 11_585),
            ImuAxis.Z to imuSample(accelX = 11_585, accelZ = 11_585),
        )

        for ((axis, sample) in samples) {
            for (inverted in listOf(false, true)) {
                val module: IBarbelTiltCenter = BarbellCenterTiltModule(
                    TiltSensorConfiguration("sensor", axis, inverted),
                )
                val state = module.update(listOf(sample)).center

                assertEquals(if (inverted) -45.0 else 45.0, requireNotNull(state.tiltDegrees), 1e-12)
            }
        }
    }

    @Test
    fun startsFromTheAccelerometerAfterADataGap() {
        val module: IBarbelTiltCenter = BarbellCenterTiltModule(TiltSensorConfiguration("sensor"))
        val cases = listOf(
            imuSample() to 0.0,
            imuSample(accelX = 16_384, accelZ = 0) to 90.0,
            imuSample(accelX = -16_384, accelZ = 0) to -90.0,
            imuSample(accelX = -11_585, accelZ = 11_585) to -45.0,
        )

        for ((index, case) in cases.withIndex()) {
            val timestampUs = index * 150_000L
            val state = module.update(listOf(case.first.copy(
                controllerTimestampUs = timestampUs,
                receptionTimestampUs = timestampUs,
            ))).center

            assertEquals(case.second, requireNotNull(state.tiltDegrees), 1e-12)
        }
    }

    @Test
    fun cannotMeasureOrCalibrateWithoutGravity() {
        val module: IBarbelTiltCenter = BarbellCenterTiltModule(TiltSensorConfiguration("sensor"))
        val samples = listOf(imuSample(accelZ = 0))
        val state = module.update(samples).center

        assertNull(state.rawTiltDegrees)
        assertNull(state.tiltDegrees)
        assertNull(state.lastUpdatedAtUs)
        module.calibrate(samples)
        assertEquals(state, module.getState().center)
    }

    @Test
    fun calibrationUsesSuppliedSamplesAsZeroAndCanBeCleared() {
        val module = BarbellCenterTiltModule(TiltSensorConfiguration("sensor"))
        val before = module.update(listOf(imuSample(controllerTimestampUs = 2_000))).center

        module.calibrate(listOf(
            imuSample(accelX = 16_384, accelZ = 0),
            imuSample(),
        ))
        val calibrated = module.getState().center
        assertEquals(45.0, requireNotNull(calibrated.calibrationOffsetDegrees), 1e-12)
        assertEquals(before, calibrated.copy(calibrationOffsetDegrees = null))
        assertEquals(-45.0, requireNotNull(calibrated.tiltDegrees), 1e-12)
        module.calibrate(emptyList())
        module.calibrate(listOf(imuSample(accelZ = 0)))
        assertThrows(IllegalArgumentException::class.java) {
            module.calibrate(listOf(imuSample(), imuSample("other")))
        }
        assertEquals(calibrated, module.getState().center)

        val relative = module.update(listOf(
            imuSample(controllerTimestampUs = 200_000, accelX = 11_585, accelZ = 11_585),
        )).center
        assertEquals(0.0, requireNotNull(relative.tiltDegrees), 1e-12)

        val cleared = module.clearCalibration().center
        assertFalse(cleared.isCalibrated)
        assertEquals(relative.copy(calibrationOffsetDegrees = null), cleared)
        assertEquals(45.0, requireNotNull(cleared.tiltDegrees), 1e-12)
    }

    @Test
    fun keepsLastReadingAndTimestampUntilAUsableSampleArrives() {
        val module: IBarbelTiltCenter = BarbellCenterTiltModule(TiltSensorConfiguration("sensor"))
        val newest = imuSample(controllerTimestampUs = 2_000, accelX = 11_585, accelZ = 11_585)
        val state = module.update(listOf(newest)).center

        assertEquals(state, module.update(emptyList()).center)
        assertEquals(state, module.update(listOf(imuSample("other"))).center)
        assertEquals(state, module.update(listOf(imuSample())).center)
        assertEquals(state, module.update(listOf(newest.copy(controllerTimestampUs = 1_999))).center)
        assertEquals(state, module.update(listOf(newest.copy(receptionTimestampUs = 2_001))).center)
        assertEquals(state, module.update(listOf(imuSample(controllerTimestampUs = 3_000, accelZ = 0))).center)

        val next = newest.copy(controllerTimestampUs = 4_000, receptionTimestampUs = 5_000)
        assertEquals(state.copy(lastUpdatedAtUs = next.receptionTimestampUs), module.update(listOf(next)).center)
    }

    @Test
    fun assignmentRetainsStateForSameConfigurationAndClearsItForChangedConfiguration() {
        val configuration = TiltSensorConfiguration("sensor")
        val module: IBarbelTiltCenter = BarbellCenterTiltModule(configuration)
        val samples = listOf(imuSample(accelX = 11_585, accelZ = 11_585))
        module.update(samples)
        module.calibrate(samples)
        val calibrated = module.getState()

        assertEquals(calibrated, module.assignDevice(configuration.copy()))

        val changed = configuration.copy(longitudinalAxis = ImuAxis.Y, invertDirection = true)
        assertEquals(TiltSensorState(configuration = changed), module.assignDevice(changed).center)
        val other = TiltSensorConfiguration("other")
        assertEquals(TiltSensorState(configuration = other), module.assignDevice(other).center)
        assertNull(module.update(listOf(imuSample())).center.rawTiltDegrees)
        assertEquals(BarbellCenterTiltState(), module.assignDevice(null))
    }

    @Test
    fun changedMountingConfigurationClearsPrivateTimestampHistory() {
        val configuration = TiltSensorConfiguration("sensor")
        val module: IBarbelTiltCenter = BarbellCenterTiltModule(configuration)
        val samples = listOf(imuSample(controllerTimestampUs = 10_000, accelX = 11_585, accelZ = 11_585))
        module.update(samples)
        module.calibrate(samples)

        module.assignDevice(configuration.copy(invertDirection = true))
        val next = imuSample(accelX = 11_585, accelZ = 11_585)
        val state = module.update(listOf(next)).center

        assertEquals(next.receptionTimestampUs, state.lastUpdatedAtUs)
        assertFalse(state.isCalibrated)
        assertEquals(-45.0, requireNotNull(state.tiltDegrees), 1e-12)
    }

    @Test
    fun resetClearsReadingsCalibrationAndGyroscopeOffset() {
        val configuration = TiltSensorConfiguration("sensor")
        val module: IBarbelTiltCenter = BarbellCenterTiltModule(configuration)
        module.update(stationarySamplesWithGyroscopeOffset())
        module.calibrate(listOf(imuSample(accelX = 11_585, accelZ = 11_585)))

        val state = module.reset()

        assertEquals(TiltSensorState(configuration = configuration), state.center)
        assertEquals(state, module.getState())
        val next = imuSample(accelX = 20_000, accelZ = 20_000, gyroY = 82)
        val resumed = module.update(listOf(next)).center
        assertEquals(next.receptionTimestampUs, resumed.lastUpdatedAtUs)
        assertEquals(45.0, requireNotNull(resumed.tiltDegrees), 1e-12)

        val following = next.copy(controllerTimestampUs = 101_000, receptionTimestampUs = 101_000)
        val integrated = module.update(listOf(following)).center
        assertEquals(44.75, requireNotNull(integrated.tiltDegrees), 0.01)
    }

    @Test
    fun resetReadingsRetainsGyroscopeOffsetUntilConfigurationChanges() {
        val configuration = TiltSensorConfiguration("sensor")
        val module: IBarbelTiltCenter = BarbellCenterTiltModule(configuration)
        module.update(stationarySamplesWithGyroscopeOffset())
        module.calibrate(listOf(imuSample(accelX = 11_585, accelZ = 11_585)))

        val afterReset = module.resetReadings().center
        assertEquals(TiltSensorState(configuration = configuration, calibrationOffsetDegrees = 45.0), afterReset)

        val movingSamples = listOf(
            imuSample(controllerTimestampUs = 1_000, accelX = 20_000, accelZ = 20_000, gyroY = 82),
            imuSample(controllerTimestampUs = 101_000, accelX = 20_000, accelZ = 20_000, gyroY = 82),
        )
        val withOffset = module.update(movingSamples).center
        assertEquals(45.0, requireNotNull(withOffset.rawTiltDegrees), 0.01)
        assertEquals(0.0, requireNotNull(withOffset.tiltDegrees), 0.01)

        module.assignDevice(configuration.copy(invertDirection = true))
        val afterAssignment = module.update(movingSamples).center
        assertFalse(afterAssignment.isCalibrated)
        assertEquals(-44.75, requireNotNull(afterAssignment.rawTiltDegrees), 0.01)
    }

    @Test
    fun rejectsBlankDeviceIdentifiers() {
        for (deviceId in listOf("", " ", "\t")) {
            assertThrows(IllegalArgumentException::class.java) { TiltSensorConfiguration(deviceId) }
        }
    }

    private fun stationarySamplesWithGyroscopeOffset() = (0..100).map { index ->
        imuSample(controllerTimestampUs = 10_000_000L + index * 100_000L, gyroY = 82)
    }
}
