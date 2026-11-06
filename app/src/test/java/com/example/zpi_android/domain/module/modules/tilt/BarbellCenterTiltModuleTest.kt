package com.example.zpi_android.domain.module.modules.tilt

import com.example.zpi_android.domain.module.imuSample
import com.example.zpi_android.domain.module.modules.tilt.impl.BarbellCenterTiltModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BarbellCenterTiltModuleTest {
    @Test
    fun unassignedModuleHasNoReadingsAndCannotCalibrate() {
        val module: IBarbelLCenter = BarbellCenterTiltModule()

        assertEquals(BarbellCenterTiltState(), module.getState())
        assertEquals(BarbellCenterTiltState(), module.update(listOf(imuSample())))
        assertFalse(module.calibrate())
    }

    @Test
    fun averagesOnlyAssignedDeviceAndRejectsBatchesOlderThanNewestSample() {
        val module: IBarbelLCenter = BarbellCenterTiltModule(TiltSensorConfiguration("center"))
        val newest = imuSample("center", controllerTimestampUs = 2_000, accelX = 2_000, accelZ = 0)

        val state = module.update(listOf(
            newest,
            imuSample("other", accelX = -30_000, accelZ = 0),
            imuSample("center", accelX = 0, accelZ = 2_000),
        )).center

        assertEquals(45.0, requireNotNull(state.tiltDegrees), 1e-12)
        assertTrue(state.updatedInLastBatch)
        assertEquals(state, module.getState().center)
        assertEquals(state.copy(updatedInLastBatch = false), module.update(listOf(
            imuSample("center", controllerTimestampUs = 1_500),
        )).center)
    }

    @Test
    fun respectsLongitudinalAxisAndInvertedMountingDirection() {
        val samples = mapOf(
            ImuAxis.X to imuSample(accelX = 1_000, accelZ = 1_000),
            ImuAxis.Y to imuSample(accelY = 1_000, accelZ = 1_000),
            ImuAxis.Z to imuSample(accelX = 1_000, accelZ = 1_000),
        )

        for ((axis, sample) in samples) {
            for (inverted in listOf(false, true)) {
                val module: IBarbelLCenter = BarbellCenterTiltModule(
                    TiltSensorConfiguration("sensor", axis, inverted),
                )
                val state = module.update(listOf(sample)).center

                assertEquals(if (inverted) -45.0 else 45.0, requireNotNull(state.tiltDegrees), 1e-12)
            }
        }
    }

    @Test
    fun handlesHorizontalVerticalAndNegativeInclinations() {
        val module: IBarbelLCenter = BarbellCenterTiltModule(TiltSensorConfiguration("sensor"))
        val cases = listOf(
            imuSample(accelX = 0, accelZ = 1_000) to 0.0,
            imuSample(accelX = 1_000, accelZ = 0) to 90.0,
            imuSample(accelX = -1_000, accelZ = 0) to -90.0,
            imuSample(accelX = -1_000, accelZ = 1_000) to -45.0,
        )

        for ((index, case) in cases.withIndex()) {
            val state = module.update(listOf(case.first.copy(
                controllerTimestampUs = index.toLong(),
                receptionTimestampUs = index.toLong(),
            ))).center

            assertEquals(case.second, requireNotNull(state.tiltDegrees), 1e-12)
        }
    }

    @Test
    fun cannotMeasureOrCalibrateWithoutGravity() {
        val module: IBarbelLCenter = BarbellCenterTiltModule(TiltSensorConfiguration("sensor"))
        val state = module.update(listOf(imuSample(accelZ = 0))).center

        assertNull(state.rawTiltDegrees)
        assertNull(state.tiltDegrees)
        assertTrue(state.updatedInLastBatch)
        assertFalse(module.calibrate())
        assertFalse(module.getState().center.isCalibrated)
    }

    @Test
    fun calibrationUsesCurrentTiltAsZeroAndCanBeCleared() {
        val module: IBarbelLCenter = BarbellCenterTiltModule(TiltSensorConfiguration("sensor"))
        module.update(listOf(imuSample(accelX = 1_000, accelZ = 1_000)))

        assertTrue(module.calibrate())
        assertTrue(module.getState().center.isCalibrated)
        assertEquals(0.0, requireNotNull(module.getState().center.tiltDegrees), 1e-12)

        val relative = module.update(listOf(imuSample(controllerTimestampUs = 2_000))).center
        assertEquals(45.0, requireNotNull(relative.calibrationOffsetDegrees), 1e-12)
        assertEquals(-45.0, requireNotNull(relative.tiltDegrees), 1e-12)

        val cleared = module.clearCalibration().center
        assertFalse(cleared.isCalibrated)
        assertEquals(relative.copy(calibrationOffsetDegrees = null), cleared)
        assertEquals(0.0, requireNotNull(cleared.tiltDegrees), 1e-12)
    }

    @Test
    fun missingAndOlderBatchesRetainLastReadingWithoutMarkingItUpdated() {
        val module: IBarbelLCenter = BarbellCenterTiltModule(TiltSensorConfiguration("sensor"))
        val newest = imuSample(controllerTimestampUs = 2_000, accelX = 1_000, accelZ = 1_000)
        val state = module.update(listOf(newest)).center
        val expected = state.copy(updatedInLastBatch = false)

        assertEquals(expected, module.update(emptyList()).center)
        assertEquals(expected, module.update(listOf(imuSample("other"))).center)
        assertEquals(expected, module.update(listOf(imuSample())).center)
        assertEquals(expected, module.update(listOf(newest.copy(controllerTimestampUs = 1_999))).center)
    }

    @Test
    fun assignmentRetainsStateForSameConfigurationAndClearsItForChangedConfiguration() {
        val configuration = TiltSensorConfiguration("sensor")
        val module: IBarbelLCenter = BarbellCenterTiltModule(configuration)
        module.update(listOf(imuSample(accelX = 1_000, accelZ = 1_000)))
        module.calibrate()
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
        val module: IBarbelLCenter = BarbellCenterTiltModule(configuration)
        module.update(listOf(imuSample(controllerTimestampUs = 10_000, accelX = 1_000, accelZ = 1_000)))
        module.calibrate()

        module.assignDevice(configuration.copy(invertDirection = true))
        val state = module.update(listOf(imuSample(accelX = 1_000, accelZ = 1_000))).center

        assertTrue(state.updatedInLastBatch)
        assertFalse(state.isCalibrated)
        assertEquals(-45.0, requireNotNull(state.tiltDegrees), 1e-12)
    }

    @Test
    fun resetRetainsAssignmentAndClearsReadingsCalibrationAndTimestampHistory() {
        val configuration = TiltSensorConfiguration("sensor")
        val module: IBarbelLCenter = BarbellCenterTiltModule(configuration)
        module.update(listOf(imuSample(controllerTimestampUs = 2_000)))
        module.calibrate()

        val state = module.reset()

        assertEquals(TiltSensorState(configuration = configuration), state.center)
        assertEquals(state, module.getState())
        assertTrue(module.update(listOf(imuSample())).center.updatedInLastBatch)
    }

    @Test
    fun rejectsBlankDeviceIdentifiers() {
        for (deviceId in listOf("", " ", "\t")) {
            assertThrows(IllegalArgumentException::class.java) { TiltSensorConfiguration(deviceId) }
        }
    }
}
