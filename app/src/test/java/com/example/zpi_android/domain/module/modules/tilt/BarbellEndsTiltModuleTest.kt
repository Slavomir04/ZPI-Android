package com.example.zpi_android.domain.module.modules.tilt

import com.example.zpi_android.domain.module.imuSample
import com.example.zpi_android.domain.module.modules.tilt.impl.BarbellEndsTiltModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BarbellEndsTiltModuleTest {
    private val left = TiltSensorConfiguration("left")
    private val right = TiltSensorConfiguration("right")

    @Test
    fun measuresEndsIndependentlyAndComputesRightMinusLeft() {
        val module: IBarbelEndsTilt = BarbellEndsTiltModule(left, right)
        assertEquals(BarbellEndsTiltState(
            left = TiltSensorState(configuration = left),
            right = TiltSensorState(configuration = right),
        ), module.getState())
        assertNull(module.getState().differenceDegrees)

        val state = module.update(listOf(
            imuSample("right", accelX = 1_000, accelZ = 1_000),
            imuSample("left", accelX = -1_000, accelZ = 1_000),
            imuSample("other", accelX = 1_000, accelZ = 0),
        ))

        assertEquals(-45.0, requireNotNull(state.left.tiltDegrees), 1e-12)
        assertEquals(45.0, requireNotNull(state.right.tiltDegrees), 1e-12)
        assertEquals(90.0, requireNotNull(state.differenceDegrees), 1e-12)
        assertTrue(state.left.updatedInLastBatch)
        assertTrue(state.right.updatedInLastBatch)
        assertEquals(state, module.getState())
    }

    @Test
    fun partialBatchUpdatesOnlyMatchingEndAndRetainsOtherReading() {
        val module: IBarbelEndsTilt = BarbellEndsTiltModule(left, right)
        val first = module.update(listOf(imuSample("left"), imuSample("right")))

        val state = module.update(listOf(
            imuSample("left", controllerTimestampUs = 2_000, accelX = 1_000, accelZ = 1_000),
        ))

        assertTrue(state.left.updatedInLastBatch)
        assertEquals(first.right.copy(updatedInLastBatch = false), state.right)
        assertEquals(-45.0, requireNotNull(state.differenceDegrees), 1e-12)
        val empty = module.update(emptyList())
        assertFalse(empty.left.updatedInLastBatch)
        assertFalse(empty.right.updatedInLastBatch)
        assertEquals(state.differenceDegrees, empty.differenceDegrees)
    }

    @Test
    fun differenceIsUnavailableUntilBothEndsHaveValidTilt() {
        val module: IBarbelEndsTilt = BarbellEndsTiltModule(left, right)

        assertNull(module.update(listOf(imuSample("left"))).differenceDegrees)
        assertNull(module.update(listOf(imuSample("right", accelZ = 0))).differenceDegrees)
        assertEquals(0.0, requireNotNull(module.update(listOf(
            imuSample("right", controllerTimestampUs = 2_000),
        )).differenceDegrees), 1e-12)
    }

    @Test
    fun duplicateDeviceAssignmentsAreRejectedWithoutChangingState() {
        assertThrows(IllegalArgumentException::class.java) { BarbellEndsTiltModule(left, left) }
        val module: IBarbelEndsTilt = BarbellEndsTiltModule(left, right)
        val state = module.update(listOf(imuSample("left"), imuSample("right")))

        assertThrows(IllegalArgumentException::class.java) { module.assignDevices(right, right) }
        assertEquals(state, module.getState())
        assertThrows(IllegalArgumentException::class.java) { module.assignDevice(BarbellSide.LEFT, right) }
        assertEquals(state, module.getState())
        assertThrows(IllegalArgumentException::class.java) { module.assignDevice(BarbellSide.RIGHT, left) }
        assertEquals(state, module.getState())
    }

    @Test
    fun calibratesAndClearsCalibrationForSelectedSideOnly() {
        val module: IBarbelEndsTilt = BarbellEndsTiltModule(left, right)
        module.update(listOf(
            imuSample("left", accelX = -1_000, accelZ = 1_000),
            imuSample("right", accelX = 1_000, accelZ = 1_000),
        ))

        assertTrue(module.calibrate(BarbellSide.LEFT))
        assertEquals(0.0, requireNotNull(module.getState().left.tiltDegrees), 1e-12)
        assertFalse(module.getState().right.isCalibrated)
        assertTrue(module.calibrate(BarbellSide.RIGHT))

        val state = module.clearCalibration(BarbellSide.LEFT)
        assertFalse(state.left.isCalibrated)
        assertEquals(-45.0, requireNotNull(state.left.tiltDegrees), 1e-12)
        assertTrue(state.right.isCalibrated)
        assertEquals(0.0, requireNotNull(state.right.tiltDegrees), 1e-12)

        val cleared = module.clearCalibration()
        assertFalse(cleared.left.isCalibrated)
        assertFalse(cleared.right.isCalibrated)
        assertEquals(90.0, requireNotNull(cleared.differenceDegrees), 1e-12)
    }

    @Test
    fun calibratesAllAssignedSensorsAtomically() {
        val module: IBarbelEndsTilt = BarbellEndsTiltModule(left, right)
        assertFalse(module.calibrate())
        assertFalse(module.calibrate(BarbellSide.LEFT))
        module.update(listOf(imuSample("left", accelX = 1_000, accelZ = 1_000)))
        assertTrue(module.calibrate(BarbellSide.LEFT))
        module.update(listOf(imuSample("left", controllerTimestampUs = 2_000)))
        val before = module.getState()

        assertFalse(module.calibrate())
        assertEquals(before, module.getState())

        module.update(listOf(imuSample("right", accelZ = 0)))
        assertFalse(module.calibrate())
        assertEquals(before.left.calibrationOffsetDegrees, module.getState().left.calibrationOffsetDegrees)

        module.update(listOf(imuSample("right", controllerTimestampUs = 2_000, accelX = 1_000, accelZ = 1_000)))
        assertTrue(module.calibrate())
        assertTrue(module.getState().left.isCalibrated)
        assertTrue(module.getState().right.isCalibrated)
        assertEquals(0.0, requireNotNull(module.getState().differenceDegrees), 1e-12)
    }

    @Test
    fun calibratesSingleAssignedEndButFailsWhenNoneAreAssigned() {
        val module: IBarbelEndsTilt = BarbellEndsTiltModule(right = right)
        module.update(listOf(imuSample("right")))

        assertTrue(module.calibrate())
        assertFalse(module.getState().left.isCalibrated)
        assertTrue(module.getState().right.isCalibrated)
        assertFalse(module.calibrate(BarbellSide.LEFT))

        module.assignDevice(BarbellSide.RIGHT, null)
        assertFalse(module.calibrate())
    }

    @Test
    fun swappingKeepsCalibrationMountingConfigurationAndReadingsWithDevice() {
        val invertedRight = right.copy(longitudinalAxis = ImuAxis.Y, invertDirection = true)
        val module: IBarbelEndsTilt = BarbellEndsTiltModule(left, invertedRight)
        module.update(listOf(
            imuSample("left", accelX = -1_000, accelZ = 1_000),
            imuSample("right", accelY = 1_000, accelZ = 1_000),
        ))
        module.calibrate(BarbellSide.LEFT)
        val before = module.getState()

        val swapped = module.swapDevices()

        assertEquals(before.left, swapped.right)
        assertEquals(before.right, swapped.left)
        assertEquals(-requireNotNull(before.differenceDegrees), requireNotNull(swapped.differenceDegrees), 1e-12)

        val updated = module.update(listOf(
            imuSample("right", controllerTimestampUs = 2_000, accelY = -1_000, accelZ = 1_000),
        ))
        assertEquals(invertedRight, updated.left.configuration)
        assertEquals(45.0, requireNotNull(updated.left.tiltDegrees), 1e-12)
        assertTrue(updated.left.updatedInLastBatch)
        assertFalse(updated.right.updatedInLastBatch)
    }

    @Test
    fun reassigningOrRemovingOneDeviceClearsOnlyItsState() {
        val module: IBarbelEndsTilt = BarbellEndsTiltModule(left, right)
        module.update(listOf(imuSample("left"), imuSample("right")))
        module.calibrate()
        val before = module.getState()

        assertEquals(before, module.assignDevices(left.copy(), right.copy()))
        val replacement = TiltSensorConfiguration("replacement")
        val replaced = module.assignDevice(BarbellSide.LEFT, replacement)
        assertEquals(TiltSensorState(configuration = replacement), replaced.left)
        assertEquals(before.right, replaced.right)

        val removed = module.assignDevice(BarbellSide.RIGHT, null)
        assertEquals(replaced.left, removed.left)
        assertEquals(TiltSensorState(), removed.right)
        assertNull(removed.differenceDegrees)
    }

    @Test
    fun resetKeepsDeviceAssignmentsAndClearsBothReadingsAndCalibrations() {
        val module: IBarbelEndsTilt = BarbellEndsTiltModule(left, right)
        module.update(listOf(
            imuSample("left", controllerTimestampUs = 2_000),
            imuSample("right", controllerTimestampUs = 2_000),
        ))
        module.calibrate()

        val state = module.reset()

        assertEquals(TiltSensorState(configuration = left), state.left)
        assertEquals(TiltSensorState(configuration = right), state.right)
        assertEquals(state, module.getState())
        assertNull(state.differenceDegrees)
        val updated = module.update(listOf(imuSample("left"), imuSample("right")))
        assertTrue(updated.left.updatedInLastBatch)
        assertTrue(updated.right.updatedInLastBatch)
    }
}
