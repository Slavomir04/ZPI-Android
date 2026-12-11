package com.example.zpi_android.ui.deviceconnection

import com.example.zpi_android.data.ImuData
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamMeterTest {

    @Test
    fun countsFramesAndTheSamplesInThem() {
        val meter = StreamMeter()
        var nowMs = 0L
        repeat(66) { frame ->
            nowMs = frame * 15L
            val readings = if (frame % 2 == 0) 2 else 1
            repeat(readings) { meter.record(sample("A", receptionUs = nowMs * 1_000), nowMs) }
        }

        val stats = meter.snapshot(nowMs).getValue("A")
        assertEquals(66, stats.framesPerSecond)
        assertEquals(99, stats.samplesPerSecond)
        assertEquals(0L, stats.lastSampleAgeMs)
    }

    @Test
    fun keepsModulesApartAndForgetsOldFrames() {
        val meter = StreamMeter(windowMs = 1_000)
        meter.record(sample("A", receptionUs = 1_000), nowMs = 0)
        meter.record(sample("B", receptionUs = 1_000), nowMs = 900)

        val later = meter.snapshot(nowMs = 1_500)
        assertEquals(0, later.getValue("A").framesPerSecond)
        assertEquals(1_500L, later.getValue("A").lastSampleAgeMs)
        assertEquals(1, later.getValue("B").framesPerSecond)
    }

    private fun sample(deviceId: String, receptionUs: Long) = ImuData(
        deviceId = deviceId,
        controllerTimestampUs = receptionUs,
        receptionTimestampUs = receptionUs,
        refreshHz = 66,
        accelRangeRaw = 1,
        gyroRangeRaw = 1,
        accelX = 0,
        accelY = 8_192,
        accelZ = 0,
        gyroX = 0,
        gyroY = 0,
        gyroZ = 0,
    )
}
