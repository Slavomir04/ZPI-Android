package com.example.zpi_android.domain.module.modules.motion

import com.example.zpi_android.domain.module.imuSample
import com.example.zpi_android.domain.module.modules.motion.impl.Bmi270MotionModule
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Bmi270MotionModuleTest {
    @Test
    fun requiresExplicitCalibrationAndKeepsEmptyUpdatesUnchanged() {
        val module = module()
        assertEquals(MotionState(), module.getState())
        assertEquals(MotionState(), module.update(emptyList()))
        val previousSample = imuSample(controllerTimestampUs = 100_000, accelX = 16_384, accelZ = 0)
        assertEquals(MotionState(), module.update(listOf(previousSample)))
        module.zeroVelocityUpdate()
        assertEquals(MotionStatus.UNRELIABLE, module.getState().estimationStatus)
        module.calibrate(listOf(imuSample(controllerTimestampUs = 0)))
        assertEquals(
            MotionState(estimationStatus = MotionStatus.TRACKING),
            module.update(listOf(imuSample(controllerTimestampUs = 100_000))),
        )
    }

    @Test
    fun emptyOrUnusableCalibrationKeepsTheInitialState() {
        val module = module()
        module.calibrate(emptyList())
        module.calibrate(listOf(imuSample(controllerTimestampUs = -1)))
        module.calibrate(listOf(imuSample(accelRangeRaw = 4)))
        module.calibrate(listOf(imuSample(accelZ = 0)))
        assertEquals(MotionState(), module.getState())
    }

    @Test
    fun unusableRecalibrationKeepsTheCurrentReferenceAndTimestamps() {
        val module = calibratedModule()
        val initial = imuSample(controllerTimestampUs = 200_000, accelX = 8_192)
        val previousState = module.update(listOf(initial))
        val invalidCalibration = imuSample(controllerTimestampUs = 300_000, accelX = 16_384, accelZ = 0)
            .copy(gyroRangeRaw = 5)

        module.calibrate(listOf(invalidCalibration))
        module.calibrate(listOf(
            imuSample(controllerTimestampUs = 400_000),
            imuSample(controllerTimestampUs = 500_000, accelZ = -16_384),
        ))
        assertEquals(previousState, module.getState())
        assertMotion(
            module.update(listOf(initial.copy(controllerTimestampUs = 300_000, receptionTimestampUs = 300_000))),
            GRAVITY / 2,
            0.0,
            0.0,
            0.15,
        )
    }

    @Test
    fun rejectsSamplesFromAnotherSensorEvenWhenTheWholeBatchIsFromThatSensor() {
        val module = module()
        assertThrows(IllegalArgumentException::class.java) {
            module.calibrate(listOf(imuSample(), imuSample("other", controllerTimestampUs = -1)))
        }
        module.update(listOf(imuSample()))
        assertThrows(IllegalArgumentException::class.java) {
            module.calibrate(listOf(imuSample("other")))
        }
        assertEquals(MotionState(), module.getState())
    }

    @Test
    fun staysAtZeroAfterStationaryCalibration() {
        val module = calibratedModule()
        val state = module.update(listOf(imuSample(controllerTimestampUs = 200_000)))
        assertEquals(MotionState(estimationStatus = MotionStatus.TRACKING), state)
    }

    @Test
    fun convertsEveryAccelerometerRangeAndIntegratesAllThreeAxes() {
        for (range in 0..3) {
            for (direction in listOf(-1, 1)) {
                val module = module()
                val oneG = 16_384 shr range
                module.calibrate(listOf(0L, 100_000L).map {
                    imuSample(controllerTimestampUs = it, accelRangeRaw = range, accelZ = oneG)
                })
                val accelerating = imuSample(
                    controllerTimestampUs = 200_000,
                    accelRangeRaw = range,
                    accelX = direction * oneG / 2,
                    accelY = direction * oneG / 4,
                    accelZ = oneG + direction * oneG / 4,
                )
                val first = module.update(listOf(accelerating))
                val ax = direction * GRAVITY / 2
                val ay = direction * GRAVITY / 4
                val az = -direction * GRAVITY / 4
                assertMotion(first, ax, ay, az, 0.05)
                val continued = module.update(listOf(accelerating.copy(controllerTimestampUs = 400_000,
                    receptionTimestampUs = 400_000)))
                assertMotion(continued, ax, ay, az, 0.25)
            }
        }
    }

    @Test
    fun alignsYWithGravityForEverySensorAxisAndSign() {
        for (axis in 0..2) {
            for (sign in listOf(-1, 1)) {
                val gravity = IntArray(3).also { it[axis] = sign * 16_384 }
                val module = module()
                module.calibrate(listOf(imuSample(controllerTimestampUs = 0,
                    accelX = gravity[0], accelY = gravity[1], accelZ = gravity[2])))
                val state = module.update(listOf(imuSample(controllerTimestampUs = 100_000,
                    accelX = gravity[0] * 3 / 2, accelY = gravity[1] * 3 / 2, accelZ = gravity[2] * 3 / 2)))
                assertMotion(state, 0.0, GRAVITY / 2, 0.0, 0.05)
            }
        }
    }

    @Test
    fun alignsYWithAnArbitraryGravityDirection() {
        val module = module()
        module.calibrate(listOf(imuSample(controllerTimestampUs = 0,
            accelX = 6_144, accelY = 8_192, accelZ = 12_288)))
        val state = module.update(listOf(imuSample(controllerTimestampUs = 100_000,
            accelX = 9_216, accelY = 12_288, accelZ = 18_432)))
        val expected = GRAVITY * sqrt(6_144.0 * 6_144 + 8_192.0 * 8_192 + 12_288.0 * 12_288) / 32_768
        assertMotion(state, 0.0, expected, 0.0, 0.05)
    }

    @Test
    fun calibratesOnlyFromSamplesWithinTheLatestWindow() {
        val module = module(calibrationWindowSeconds = 0.2)
        module.calibrate(listOf(
            imuSample(controllerTimestampUs = 1_100_000),
            imuSample(controllerTimestampUs = 0, accelX = 16_384, accelZ = 0),
            imuSample(controllerTimestampUs = 1_000_000),
        ))
        val state = module.update(listOf(imuSample(controllerTimestampUs = 1_200_000, accelX = 8_192)))
        assertMotion(state, GRAVITY / 2, 0.0, 0.0, 0.05)
    }

    @Test
    fun averagesCalibrationSamplesAndRemovesGyroscopeBias() {
        val module = module()
        module.calibrate(listOf(
            imuSample(controllerTimestampUs = 0, accelX = -100, gyroX = 200, gyroY = -300, gyroZ = 100),
            imuSample(controllerTimestampUs = 100_000, accelX = 100, gyroX = 200, gyroY = -300, gyroZ = 100),
            imuSample(controllerTimestampUs = 150_000, accelRangeRaw = 4),
        ))
        val state = module.update(listOf(imuSample(controllerTimestampUs = 1_000_000,
            gyroX = 200, gyroY = -300, gyroZ = 100)))
        assertEquals(MotionState(estimationStatus = MotionStatus.TRACKING), state)
    }

    @Test
    fun removesTheMeasuredRestingGravityMagnitude() {
        val module = module()
        module.calibrate(listOf(imuSample(controllerTimestampUs = 0, accelZ = 16_500)))
        val state = module.update(listOf(imuSample(controllerTimestampUs = 100_000, accelZ = 16_500)))
        assertEquals(MotionState(estimationStatus = MotionStatus.TRACKING), state)
    }

    @Test
    fun compensatesRotationAndUsesEveryGyroscopeRange() {
        val sensitivities = listOf(16.384, 32.768, 65.536, 131.072, 262.144)
        for ((range, sensitivity) in sensitivities.withIndex()) {
            val module = module()
            module.calibrate(listOf(imuSample(controllerTimestampUs = 0).copy(gyroRangeRaw = range)))
            val gyroRaw = (90 * sensitivity).roundToInt()
            val rate = gyroRaw / sensitivity * PI / 180
            for (step in 1..100) {
                val angle = rate * (step - 0.5) * 0.01
                val sample = imuSample(controllerTimestampUs = step * 10_000L,
                    accelY = (16_384 * sin(angle)).roundToInt(),
                    accelZ = (16_384 * cos(angle)).roundToInt(), gyroX = gyroRaw)
                    .copy(gyroRangeRaw = range)
                val state = module.update(listOf(sample))
                assertEquals(0.0, state.accX, 0.001)
                assertEquals(0.0, state.accY, 0.001)
                assertEquals(0.0, state.accZ, 0.001)
            }
            assertEquals(0.0, module.getState().speedMetersPerSecond, 0.001)
        }
    }

    @Test
    fun keepsTheCalibratedFrameWhileAcceleratingAndRotatingAroundGravity() {
        for (direction in listOf(-1, 1)) {
            val module = calibratedModule()
            val rate = direction * 2_949 / 32.768 * PI / 180
            for (step in 1..100) {
                val angle = rate * (step - 0.5) * 0.01
                val sample = imuSample(
                    controllerTimestampUs = 100_000 + step * 10_000L,
                    accelX = (8_192 * cos(angle) + 4_096 * sin(angle)).roundToInt(),
                    accelY = (-8_192 * sin(angle) + 4_096 * cos(angle)).roundToInt(),
                    gyroZ = direction * 2_949,
                )
                val state = module.update(listOf(sample))
                assertEquals(GRAVITY / 2, state.accX, 0.001)
                assertEquals(0.0, state.accY, 0.001)
                assertEquals(-GRAVITY / 4, state.accZ, 0.001)
            }
            val state = module.getState()
            assertEquals(GRAVITY / 2 * 0.995, state.velX, 0.001)
            assertEquals(0.0, state.velY, 0.001)
            assertEquals(-GRAVITY / 4 * 0.995, state.velZ, 0.001)
        }
    }

    @Test
    fun keepsVelocityWhenAccelerationReturnsToZero() {
        val module = calibratedModule()
        module.update(listOf(imuSample(controllerTimestampUs = 200_000, accelX = 8_192)))
        val coasting = module.update(listOf(imuSample(controllerTimestampUs = 300_000)))
        val later = module.update(listOf(imuSample(controllerTimestampUs = 1_300_000)))
        assertTrue(coasting.velX > 0.0)
        assertEquals(coasting.velX, later.velX, 1e-9)
        assertEquals(MotionStatus.TRACKING, later.estimationStatus)
    }

    @Test
    fun zeroVelocityUpdateKeepsAccelerationAndCalibration() {
        val module = calibratedModule()
        val moving = module.update(listOf(imuSample(controllerTimestampUs = 200_000, accelX = 8_192)))
        module.zeroVelocityUpdate()
        assertEquals(moving.copy(velX = 0.0, velY = 0.0, velZ = 0.0), module.getState())
        val continued = module.update(listOf(imuSample(controllerTimestampUs = 300_000, accelX = 8_192)))
        assertEquals(moving.accX * 0.1, continued.velX, 1e-9)
    }

    @Test
    fun toleranceLimitsAccumulatedErrorRatherThanSpeed() {
        val module = calibratedModule(maximumVelocityTolerance = 0.06)
        val tracking = module.update(listOf(imuSample(controllerTimestampUs = 200_000, accelX = 8_192)))
        assertTrue(tracking.speedMetersPerSecond > 0.06)
        assertEquals(MotionStatus.TRACKING, tracking.estimationStatus)
        val unreliable = module.update(listOf(imuSample(controllerTimestampUs = 300_000, accelX = 8_192)))
        assertEquals(MotionStatus.UNRELIABLE, unreliable.estimationStatus)
        assertTrue(unreliable.velX > tracking.velX)
        module.zeroVelocityUpdate()
        val reference = module.getState()
        assertEquals(MotionStatus.TRACKING, reference.estimationStatus)
        assertEquals(0.0, reference.speedMetersPerSecond, 0.0)
        assertEquals(unreliable.accX, reference.accX, 0.0)
        val resumed = module.update(listOf(imuSample(controllerTimestampUs = 350_000, accelX = 8_192)))
        assertEquals(MotionStatus.TRACKING, resumed.estimationStatus)
        assertEquals(GRAVITY / 2 * 0.05, resumed.velX, 1e-9)
    }

    @Test
    fun accumulatesUncertaintyEvenForStationaryMeasurements() {
        val module = calibratedModule(maximumVelocityTolerance = 0.06)
        assertEquals(MotionStatus.TRACKING,
            module.update(listOf(imuSample(controllerTimestampUs = 200_000))).estimationStatus)
        val state = module.update(listOf(imuSample(controllerTimestampUs = 300_000)))
        assertEquals(MotionStatus.UNRELIABLE, state.estimationStatus)
        assertEquals(0.0, state.speedMetersPerSecond, 0.0)
    }

    @Test
    fun sortsBatchesAndIgnoresDuplicateAndOlderSamples() {
        val module = calibratedModule()
        val first = imuSample(controllerTimestampUs = 200_000, accelX = 8_192)
        val second = imuSample(controllerTimestampUs = 300_000, accelX = 8_192)
        val state = module.update(listOf(second, first))
        assertEquals(GRAVITY / 2 * 0.15, state.velX, 1e-9)
        assertEquals(state, module.update(listOf(first, second)))
        assertEquals(state, module.update(emptyList()))
        assertEquals(state, module.update(listOf(imuSample(controllerTimestampUs = 50_000))))
        assertEquals(state, module.getState())
    }

    @Test
    fun integratesControllerTimeRegardlessOfReceptionDelays() {
        val module = calibratedModule()
        val state = module.update(listOf(imuSample(controllerTimestampUs = 200_000,
            receptionTimestampUs = 50_000_000, accelX = 8_192)))
        assertEquals(GRAVITY / 2 * 0.05, state.velX, 1e-9)
    }

    @Test
    fun handlesControllerTimestampWrapWithinABatch() {
        val module = module()
        val first = imuSample(controllerTimestampUs = 0xFFFF_0000L, receptionTimestampUs = 0)
        val last = imuSample(controllerTimestampUs = 34_464, receptionTimestampUs = 0)
        module.calibrate(listOf(last, first))
        val state = module.update(listOf(imuSample(controllerTimestampUs = 134_464,
            receptionTimestampUs = 100_000, accelX = 8_192)))
        assertMotion(state, GRAVITY / 2, 0.0, 0.0, 0.05)
    }

    @Test
    fun recalibrationChangesTheReferenceAndResetsVelocity() {
        val module = calibratedModule()
        module.update(listOf(imuSample(controllerTimestampUs = 200_000, accelX = 8_192)))
        module.calibrate(listOf(
            imuSample(controllerTimestampUs = 1_000_000, accelX = 16_384, accelZ = 0),
            imuSample(controllerTimestampUs = 1_100_000, accelX = 16_384, accelZ = 0),
        ))
        assertEquals(MotionState(estimationStatus = MotionStatus.TRACKING), module.getState())
        val state = module.update(listOf(imuSample(controllerTimestampUs = 1_200_000,
            accelX = 16_384, accelZ = 8_192)))
        assertMotion(state, GRAVITY / 2, 0.0, 0.0, 0.05)
    }

    @Test
    fun resetClearsCalibrationAndTimestamps() {
        val module = calibratedModule()
        module.update(listOf(imuSample(controllerTimestampUs = 200_000, accelX = 8_192)))
        assertEquals(MotionState(), module.reset())
        assertEquals(MotionState(), module.update(listOf(imuSample(controllerTimestampUs = 0))))
        module.calibrate(listOf(imuSample(controllerTimestampUs = 0)))
        assertMotion(
            module.update(listOf(imuSample(controllerTimestampUs = 100_000, accelX = 8_192))),
            GRAVITY / 2,
            0.0,
            0.0,
            0.05,
        )
    }

    @Test
    fun rejectsInvalidConfiguration() {
        for (tolerance in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { module(maximumVelocityTolerance = tolerance) }
        }
        for (window in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { module(calibrationWindowSeconds = window) }
        }
    }

    private fun module(
        maximumVelocityTolerance: Double = 100.0,
        calibrationWindowSeconds: Double = 0.2,
    ) = Bmi270MotionModule(maximumVelocityTolerance, calibrationWindowSeconds)

    private fun calibratedModule(maximumVelocityTolerance: Double = 100.0): Bmi270MotionModule =
        module(maximumVelocityTolerance).also {
            it.calibrate(listOf(imuSample(controllerTimestampUs = 0), imuSample(controllerTimestampUs = 100_000)))
        }

    private fun assertMotion(state: MotionState, ax: Double, ay: Double, az: Double, integratedSeconds: Double) {
        assertEquals(MotionStatus.TRACKING, state.estimationStatus)
        assertEquals(ax, state.accX, 1e-9)
        assertEquals(ay, state.accY, 1e-9)
        assertEquals(az, state.accZ, 1e-9)
        assertEquals(ax * integratedSeconds, state.velX, 1e-9)
        assertEquals(ay * integratedSeconds, state.velY, 1e-9)
        assertEquals(az * integratedSeconds, state.velZ, 1e-9)
    }

    private companion object {
        const val GRAVITY = 9.80665
    }
}
