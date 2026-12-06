package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.data.ImuData
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarTiltEstimatorTest {

    @Test
    fun measuresTheTiltOfABarbellStandingStill() {
        val bar = Bar(rightEndUpDegrees = -5.0)
        bar.hold(seconds = 0.5)

        assertEquals(-5.0, bar.estimator.degrees!!, 0.05)
    }

    @Test
    fun followsTheTiltWhileTheBarbellAccelerates() {
        val bar = Bar()
        bar.hold(seconds = 1.0)
        bar.turn(rightEndUpDps = 10.0, seconds = 1.0, force = 1.3, alongBarG = 0.3)

        assertTrue(abs(bar.accelerometerOnly() - 10.0) > 5.0)
        assertEquals(10.0, bar.estimator.degrees!!, 0.3)
        bar.hold(seconds = 1.0)
        assertEquals(10.0, bar.estimator.degrees!!, 0.2)
    }

    @Test
    fun learnsTheGyroscopeOffsetWhileTheModuleStandsStill() {
        val bar = Bar(gyroOffsetDps = 2.5)
        bar.hold(seconds = 10.0)
        bar.turn(rightEndUpDps = 5.0, seconds = 2.0, force = 1.3, alongBarG = 0.3)

        assertEquals(10.0, bar.estimator.degrees!!, 0.5)
    }

    @Test
    fun startsFromTheAccelerometerAfterABreakInDataOrAReset() {
        val bar = Bar()
        bar.hold(seconds = 0.5)
        bar.rightEndUpDegrees = 20.0
        bar.timestampUs += 300_000
        bar.hold(seconds = 0.005)
        assertEquals(20.0, bar.estimator.degrees!!, 0.05)

        bar.estimator.reset()
        assertNull(bar.estimator.degrees)
        bar.rightEndUpDegrees = -3.0
        bar.hold(seconds = 0.005)
        assertEquals(-3.0, bar.estimator.degrees!!, 0.05)
    }

    @Test
    fun integratesAcrossTheOverflowOfTheModuleClock() {
        val bar = Bar()
        bar.timestampUs = 0xFFFF_FFFFL - 600_000
        bar.hold(seconds = 0.5)
        bar.turn(rightEndUpDps = 5.0, seconds = 1.0, force = 1.3, alongBarG = 0.3)

        assertTrue(bar.timestampUs > 0xFFFF_FFFFL)
        assertEquals(5.0, bar.estimator.degrees!!, 0.3)
    }

    /**
     * Module on a barbell at 200 Hz, mounted with its Z axis along the barbell towards the left end and its X axis
     * horizontal, so the barbell turns about X.
     */
    private class Bar(var rightEndUpDegrees: Double = 0.0, private val gyroOffsetDps: Double = 0.0) {
        val estimator = BarTiltEstimator()
        var timestampUs = 1_000_000L
        private var lastSample: ImuData? = null

        fun hold(seconds: Double) = move(0.0, seconds, force = 1.0, alongBarG = 0.0)

        fun turn(rightEndUpDps: Double, seconds: Double, force: Double, alongBarG: Double) = move(rightEndUpDps, seconds, force, alongBarG)

        /** Angle of the last sample from the accelerometer alone. */
        fun accelerometerOnly(): Double {
            val sample = lastSample!!
            return -Math.toDegrees(atan2(sample.accelZ.toDouble(), sample.accelY.toDouble()))
        }

        private fun move(rightEndUpDps: Double, seconds: Double, force: Double, alongBarG: Double) {
            repeat((seconds * 200).roundToInt().coerceAtLeast(1)) {
                timestampUs += 5_000
                rightEndUpDegrees += rightEndUpDps * 0.005
                val zElevation = Math.toRadians(-rightEndUpDegrees)
                val sample = ImuData(
                    deviceId = "module",
                    controllerTimestampUs = timestampUs and 0xFFFF_FFFFL,
                    receptionTimestampUs = 0,
                    refreshHz = 200,
                    accelRangeRaw = 1,
                    gyroRangeRaw = 1,
                    accelX = 0,
                    accelY = (force * cos(zElevation) * 8_192).roundToInt().toShort(),
                    accelZ = ((force * sin(zElevation) + alongBarG) * 8_192).roundToInt().toShort(),
                    gyroX = ((rightEndUpDps + gyroOffsetDps) * 32.768).roundToInt().toShort(),
                    gyroY = 0,
                    gyroZ = 0,
                )
                lastSample = sample
                estimator.add(sample)
            }
        }
    }
}
