package com.example.zpi_android.domain.module

import com.example.zpi_android.data.ImuData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.ln

class ImuLowPassFilterTest {
    private val halfStepCutoffHz = ln(2.0) / (2.0 * PI * 0.01)

    @Test
    fun filtersAcrossUnsignedControllerTimestampWrap() {
        val filter = halfStepFilter()
        filter(listOf(sample(0xFFFF_FFFFL - 4_999, 0)))
        assertEquals(500.toShort(), filter(listOf(sample(5_000, 1_000))).single().accelX)
    }

    @Test
    fun rejectsInvalidCutoffFrequencies() {
        for (cutoff in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { ImuLowPassFilter(accelCutoffHz = cutoff) }
            assertThrows(IllegalArgumentException::class.java) { ImuLowPassFilter(gyroCutoffHz = cutoff) }
        }
    }

    @Test
    fun emptyBatchDoesNotChangeHistoryAndFirstSamplePassesThrough() {
        val filter = halfStepFilter()
        val first = sample(0, 0)

        assertTrue(filter(emptyList()).isEmpty())
        assertSame(first, filter(listOf(first)).single())
        assertTrue(filter(emptyList()).isEmpty())
        assertEquals(500.toShort(), filter(listOf(sample(10_000, 1_000))).single().accelX)
    }

    @Test
    fun smoothsEveryAxisWithSeparateAccelerationAndGyroscopeCutoffsAndPreservesMetadata() {
        val filter = ImuLowPassFilter(
            accelCutoffHz = halfStepCutoffHz,
            gyroCutoffHz = 2.0 * halfStepCutoffHz,
        )
        filter(listOf(sample(0, 0)))
        val input = imuSample(
            controllerTimestampUs = 10_000,
            receptionTimestampUs = 987_654,
            accelRangeRaw = 2,
            accelX = 1_200,
            accelY = -2_400,
            accelZ = 3_600,
            gyroX = -1_000,
            gyroY = 2_000,
            gyroZ = -3_000,
        ).copy(refreshHz = 25, gyroRangeRaw = 3)

        val output = filter(listOf(input)).single()

        assertEquals(input.copy(
            accelX = 600,
            accelY = -1_200,
            accelZ = 1_800,
            gyroX = -750,
            gyroY = 1_500,
            gyroZ = -2_250,
        ), output)
        assertEquals(1_200.toShort(), input.accelX)
        assertEquals((-1_000).toShort(), input.gyroX)
    }

    @Test
    fun usesActualControllerIntervals() {
        val filter = halfStepFilter()
        filter(listOf(sample(0, 0)))

        val second = filter(listOf(sample(10_000, 1_000))).single()
        val third = filter(listOf(sample(30_000, 1_000))).single()

        assertEquals(sample(10_000, 500), second)
        assertEquals(sample(30_000, 875), third)
    }

    @Test
    fun keepsFractionalHistoryUntilOutputIsRounded() {
        val filter = ImuLowPassFilter(-ln(0.75) / (2.0 * PI * 0.01), -ln(0.75) / (2.0 * PI * 0.01))
        filter(listOf(sample(0, 0)))

        val result = filter(listOf(sample(10_000, 1), sample(20_000, 1), sample(30_000, 1)))

        assertEquals(listOf(sample(10_000, 0), sample(20_000, 0), sample(30_000, 1)), result)
    }

    @Test
    fun keepsIndependentHistoryForInterleavedDevicesAndPreservesInputOrder() {
        val filter = halfStepFilter()
        val firstLeft = sample(0, 0, "left")
        val firstRight = sample(0, 1_000, "right")

        val result = filter(listOf(
            firstLeft,
            firstRight,
            sample(10_000, 1_000, "left"),
            sample(10_000, -1_000, "right"),
        ))

        assertSame(firstLeft, result[0])
        assertSame(firstRight, result[1])
        assertEquals(sample(10_000, 500, "left"), result[2])
        assertEquals(sample(10_000, 0, "right"), result[3])
    }

    @Test
    fun ignoresRepeatedAndOlderTimestamps() {
        val filter = halfStepFilter()
        filter(listOf(sample(1_000, 0)))
        val duplicate = sample(1_000, 10_000)
        val older = sample(0, -10_000)

        val ignored = filter(listOf(duplicate, older))

        assertSame(duplicate, ignored[0])
        assertSame(older, ignored[1])
        assertEquals(sample(11_000, 500), filter(listOf(sample(11_000, 1_000))).single())
    }

    @Test
    fun constantReadingsStayUnchangedIncludingShortExtremes() {
        val filter = halfStepFilter()
        val first = imuSample(
            controllerTimestampUs = 0,
            accelX = Short.MIN_VALUE.toInt(),
            accelY = Short.MAX_VALUE.toInt(),
            accelZ = 0,
            gyroX = Short.MAX_VALUE.toInt(),
            gyroY = Short.MIN_VALUE.toInt(),
        )
        val second = first.copy(controllerTimestampUs = 10_000, receptionTimestampUs = 10_000)

        assertEquals(listOf(first, second), filter(listOf(first, second)))
    }

    @Test
    fun resettingOneDeviceRetainsOtherDevicesHistory() {
        val filter = halfStepFilter()
        filter(listOf(sample(0, 0, "left"), sample(0, 0, "right")))
        filter(listOf(sample(10_000, 1_000, "left"), sample(10_000, 1_000, "right")))

        filter.reset("left")
        filter.reset("unknown")

        val left = sample(20_000, 1_000, "left")
        val result = filter(listOf(left, sample(20_000, 1_000, "right")))
        assertSame(left, result[0])
        assertEquals(sample(20_000, 750, "right"), result[1])
    }

    @Test
    fun resettingAllDevicesAllowsFreshReadingsWithEarlierTimestamps() {
        val filter = halfStepFilter()
        filter(listOf(sample(10_000, 0, "left"), sample(10_000, 0, "right")))
        filter(listOf(sample(20_000, 1_000, "left"), sample(20_000, 1_000, "right")))

        filter.reset()

        val left = sample(0, -1_000, "left")
        val right = sample(0, 1_000, "right")
        val result = filter(listOf(left, right))
        assertSame(left, result[0])
        assertSame(right, result[1])
        assertEquals(sample(10_000, 0, "left"), filter(listOf(sample(10_000, 1_000, "left"))).single())
    }

    private fun halfStepFilter() = ImuLowPassFilter(halfStepCutoffHz, halfStepCutoffHz)

    private fun sample(timestampUs: Long, value: Int, deviceId: String = "sensor"): ImuData = imuSample(
        deviceId = deviceId,
        controllerTimestampUs = timestampUs,
        accelX = value,
        accelY = value,
        accelZ = value,
        gyroX = value,
        gyroY = value,
        gyroZ = value,
    )
}
