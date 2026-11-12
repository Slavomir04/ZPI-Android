package com.example.zpi_android.domain.module.modules.motion

import com.example.zpi_android.domain.module.imuSample
import com.example.zpi_android.domain.module.modules.motion.impl.Bmi270MotionConfiguration
import com.example.zpi_android.domain.module.modules.motion.impl.Bmi270MotionModuleModule
import com.example.zpi_android.domain.module.modules.motion.impl.InertialConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Bmi270MotionModuleTest {
    @Test
    fun zeroVelocityUpdateKeepsCalibrationAndAccelerationForEveryDevice() {
        val module: IMotionModule = Bmi270MotionModuleModule.create()
        module.update(listOf(0L, 500_000L).flatMap { timestamp ->
            listOf(imuSample("left", timestamp), imuSample("right", timestamp))
        })
        val moving = module.update(listOf(
            imuSample("left", 600_000, accelX = 8_192),
            imuSample("right", 600_000, accelX = -8_192),
        )).devices
        assertTrue(moving.getValue("left").velX > 0.0)
        assertTrue(moving.getValue("right").velX < 0.0)

        module.zeroVelocityUpdate()

        val zeroed = module.getState()
        assertEquals(setOf("left", "right"), zeroed.updatedDeviceIds)
        moving.forEach { (deviceId, reading) ->
            assertEquals(reading.copy(velX = 0.0, velY = 0.0, velZ = 0.0), zeroed.devices.getValue(deviceId))
        }
        val continued = module.update(listOf(
            imuSample("left", 700_000, accelX = 8_192),
            imuSample("right", 700_000, accelX = -8_192),
        ))
        moving.forEach { (deviceId, reading) ->
            assertEquals(reading.accX * 0.1, continued.devices.getValue(deviceId).velX, 1e-9)
            assertEquals(MotionStatus.TRACKING, continued.devices.getValue(deviceId).estimationStatus)
        }
    }

    @Test
    fun calibrationRestartsStationaryReferenceWithoutRemovingDeviceState() {
        val module: IMotionModule = Bmi270MotionModuleModule.create()
        module.calibrate()
        assertEquals(MotionState(), module.getState())
        module.update(listOf(
            imuSample(controllerTimestampUs = 0),
            imuSample(controllerTimestampUs = 500_000),
            imuSample(controllerTimestampUs = 600_000, accelRangeRaw = 4),
        ))
        assertEquals(MotionStatus.INTERRUPTED, module.getState().devices.getValue("sensor").estimationStatus)

        module.calibrate()

        val recalibrating = module.getState().devices.getValue("sensor")
        assertEquals(MotionStatus.INITIALIZING, recalibrating.estimationStatus)
        assertEquals(0.0, recalibrating.speedMetersPerSecond, 0.0)
        val stationary = module.update(listOf(
            imuSample(controllerTimestampUs = 700_000, accelX = 16_384, accelZ = 0),
            imuSample(controllerTimestampUs = 1_200_000, accelX = 16_384, accelZ = 0),
        )).devices.getValue("sensor")
        assertEquals(MotionStatus.STATIONARY, stationary.estimationStatus)
        val moving = module.update(listOf(
            imuSample(controllerTimestampUs = 1_300_000, accelX = 16_384, accelZ = 8_192),
        )).devices.getValue("sensor")
        assertEquals(0.0, moving.accX, 1e-9)
        assertEquals(9.80665 / 2, moving.accZ, 1e-9)
    }

    @Test
    fun startsWithoutDeviceReadings() {
        val module: IMotionModule = Bmi270MotionModuleModule()

        assertEquals(MotionState(), module.getState())
        assertEquals(MotionState(), module.update(emptyList()))
    }

    @Test
    fun keepsIndependentDeviceReadingsAndReportsUpdatedDevices() {
        val module: IMotionModule = Bmi270MotionModuleModule()
        val first = module.update(listOf(
            imuSample("left"),
            imuSample("right", gyroX = 6_000),
        ))

        assertEquals(setOf("left", "right"), first.updatedDeviceIds)
        assertEquals(MotionStatus.INITIALIZING, first.devices.getValue("left").estimationStatus)
        assertEquals(MotionStatus.INITIALIZING, first.devices.getValue("right").estimationStatus)

        val updated = module.update(listOf(imuSample("left", controllerTimestampUs = 501_000)))

        assertEquals(setOf("left"), updated.updatedDeviceIds)
        assertEquals(MotionStatus.STATIONARY, updated.devices.getValue("left").estimationStatus)
        assertEquals(first.devices.getValue("right"), updated.devices.getValue("right"))
        assertEquals("left", updated.devices.getValue("left").deviceId)
        assertEquals(updated, module.getState())
        assertEquals(updated.copy(updatedDeviceIds = emptySet()), module.update(emptyList()))
    }

    @Test
    fun sortsBatchBeforeProcessingAndIgnoresRepeatedOrOlderReadings() {
        val module: IMotionModule = Bmi270MotionModuleModule()
        val oldest = imuSample(controllerTimestampUs = 0)
        val newest = imuSample(controllerTimestampUs = 500_000)

        val state = module.update(listOf(newest, oldest))

        assertEquals(MotionStatus.STATIONARY, state.devices.getValue("sensor").estimationStatus)
        assertEquals(state.copy(updatedDeviceIds = emptySet()), module.update(listOf(oldest, newest)))
    }

    @Test
    fun exposesStationaryStateAfterInitialization() {
        val module: IMotionModule = Bmi270MotionModuleModule.create()
        val initial = module.update(listOf(imuSample(controllerTimestampUs = 0)))

        assertEquals(MotionStatus.INITIALIZING, initial.devices.getValue("sensor").estimationStatus)

        val state = module.update(listOf(imuSample(controllerTimestampUs = 500_000)))
            .devices.getValue("sensor")

        assertEquals(MotionStatus.STATIONARY, state.estimationStatus)
        assertEquals(0.0, state.velX, 0.0)
        assertEquals(0.0, state.velY, 0.0)
        assertEquals(0.0, state.velZ, 0.0)
        assertEquals(0.0, state.accX, 0.0)
        assertEquals(0.0, state.accY, 0.0)
        assertEquals(0.0, state.accZ, 0.0)
        assertEquals(0.0, state.speedMetersPerSecond, 0.0)
    }

    @Test
    fun exposesPhysicalUnitsForEveryAccelerometerRangeAndDirection() {
        for (range in 0..3) {
            for (direction in listOf(-1, 1)) {
                val module: IMotionModule = Bmi270MotionModuleModule()
                val oneG = 16_384 shr range
                module.update(listOf(
                    imuSample(controllerTimestampUs = 0, accelRangeRaw = range, accelZ = oneG),
                    imuSample(controllerTimestampUs = 500_000, accelRangeRaw = range, accelZ = oneG),
                ))

                val state = module.update(listOf(imuSample(
                    controllerTimestampUs = 600_000,
                    accelRangeRaw = range,
                    accelX = direction * oneG / 2,
                    accelZ = oneG,
                ))).devices.getValue("sensor")

                val expectedAcceleration = direction * 9.80665 / 2.0
                val expectedVelocity = expectedAcceleration * 0.1 / 2.0
                assertEquals(MotionStatus.TRACKING, state.estimationStatus)
                assertEquals(expectedAcceleration, state.accX, 1e-9)
                assertEquals(0.0, state.accY, 1e-9)
                assertEquals(0.0, state.accZ, 1e-9)
                assertEquals(expectedVelocity, state.velX, 1e-9)
                assertEquals(0.0, state.velY, 1e-9)
                assertEquals(0.0, state.velZ, 1e-9)
                assertEquals(kotlin.math.abs(expectedVelocity), state.speedMetersPerSecond, 1e-9)
            }
        }
    }

    @Test
    fun appliesPerAxisBiasAndScaleBeforePublishingScalarState() {
        val accelerationUnit = 9.80665 / 16_384
        val angularVelocityUnit = 1.0 / 32.768
        val module: IMotionModule = Bmi270MotionModuleModule(Bmi270MotionConfiguration(
            inertial = InertialConfiguration(
                accelerationBiasX = 1_000 * accelerationUnit,
                accelerationBiasY = -500 * accelerationUnit,
                accelerationBiasZ = 400 * accelerationUnit,
                angularVelocityBiasX = 500 * angularVelocityUnit,
                angularVelocityBiasY = -300 * angularVelocityUnit,
                angularVelocityBiasZ = 100 * angularVelocityUnit,
                accelerationScaleX = 2.0,
                accelerationScaleY = 3.0,
                accelerationScaleZ = 4.0,
                angularVelocityScaleX = 2.0,
                angularVelocityScaleY = 3.0,
                angularVelocityScaleZ = 4.0,
            ),
        ))
        module.update(listOf(0L, 500_000L).map { timestamp ->
            imuSample(
                controllerTimestampUs = timestamp,
                accelX = 1_000, accelY = -500, accelZ = 4_496,
                gyroX = 500, gyroY = -300, gyroZ = 100,
            )
        })

        val state = module.update(listOf(imuSample(
            controllerTimestampUs = 600_000,
            accelX = 3_048, accelY = -1_524, accelZ = 6_544,
            gyroX = 500, gyroY = -300, gyroZ = 100,
        ))).devices.getValue("sensor")

        assertEquals(MotionStatus.TRACKING, state.estimationStatus)
        assertEquals(9.80665 / 4, state.accX, 1e-9)
        assertEquals(-3 * 9.80665 / 16, state.accY, 1e-9)
        assertEquals(9.80665 / 2, state.accZ, 1e-9)
        assertEquals(9.80665 / 80, state.velX, 1e-9)
        assertEquals(-3 * 9.80665 / 320, state.velY, 1e-9)
        assertEquals(9.80665 / 40, state.velZ, 1e-9)
    }

    @Test
    fun reportsInvalidMeasurementsAsInterruptedUntilReset() {
        val module: IMotionModule = Bmi270MotionModuleModule()
        module.update(listOf(imuSample(controllerTimestampUs = 0)))

        val invalid = module.update(listOf(imuSample(controllerTimestampUs = 1_000, accelRangeRaw = 4)))
            .devices.getValue("sensor")
        assertEquals(MotionStatus.INTERRUPTED, invalid.estimationStatus)
        assertEquals(0.0, invalid.velX, 0.0)
        assertEquals(0.0, invalid.velY, 0.0)
        assertEquals(0.0, invalid.velZ, 0.0)
        assertEquals(MotionStatus.INTERRUPTED, module.update(listOf(
            imuSample(controllerTimestampUs = 2_000),
        )).devices.getValue("sensor").estimationStatus)

        assertEquals(MotionState(), module.reset())
        assertEquals(MotionStatus.INITIALIZING, module.update(listOf(
            imuSample(controllerTimestampUs = 0),
        )).devices.getValue("sensor").estimationStatus)
    }

    @Test
    fun reportsSamplingGapAsInterrupted() {
        val module: IMotionModule = Bmi270MotionModuleModule()
        module.update(listOf(
            imuSample(controllerTimestampUs = 0),
            imuSample(controllerTimestampUs = 500_000),
        ))

        val state = module.update(listOf(imuSample(controllerTimestampUs = 1_000_001)))
            .devices.getValue("sensor")

        assertEquals(MotionStatus.INTERRUPTED, state.estimationStatus)
        assertEquals(0.0, state.velX, 0.0)
        assertEquals(0.0, state.velY, 0.0)
        assertEquals(0.0, state.velZ, 0.0)
    }

    @Test
    fun reportsUnreliableEstimateWhenDriftBudgetIsExceeded() {
        val module: IMotionModule = Bmi270MotionModuleModule(Bmi270MotionConfiguration(
            inertial = InertialConfiguration(maximumPositionUncertaintyMeters = 0.000001),
        ))
        module.update(listOf(
            imuSample(controllerTimestampUs = 0),
            imuSample(controllerTimestampUs = 500_000),
        ))

        val state = module.update(listOf(imuSample(controllerTimestampUs = 600_000, accelX = 8_192)))
            .devices.getValue("sensor")

        assertEquals(MotionStatus.UNRELIABLE, state.estimationStatus)
        assertEquals(0.0, state.velX, 0.0)
        assertEquals(0.0, state.velY, 0.0)
        assertEquals(0.0, state.velZ, 0.0)
        assertEquals(0.0, state.accX, 0.0)
        assertEquals(0.0, state.accY, 0.0)
        assertEquals(0.0, state.accZ, 0.0)
    }
}
