package com.example.zpi_android.domain.module

import com.example.zpi_android.data.ImuData
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt

class ImuLowPassFilter(
    private val accelCutoffHz: Double = 5.0,
    private val gyroCutoffHz: Double = 10.0
) : (List<ImuData>) -> List<ImuData> {

    init {
        require(accelCutoffHz > 0.0)
        require(gyroCutoffHz > 0.0)
    }

    private data class DeviceState(
        var timestampUs: Long,
        val accel: DoubleArray,
        val gyro: DoubleArray
    )

    private val states = mutableMapOf<String, DeviceState>()

    override fun invoke(data: List<ImuData>): List<ImuData> =
        data.map { sample ->
            filter(sample)
        }

    private fun filter(sample: ImuData): ImuData {
        val timestamp = sample.controllerTimestampUs

        val accel = doubleArrayOf(
            sample.accelX.toDouble(),
            sample.accelY.toDouble(),
            sample.accelZ.toDouble()
        )

        val gyro = doubleArrayOf(
            sample.gyroX.toDouble(),
            sample.gyroY.toDouble(),
            sample.gyroZ.toDouble()
        )

        val state = states[sample.deviceId]

        if (state == null) {
            states[sample.deviceId] = DeviceState(
                timestampUs = timestamp,
                accel = accel,
                gyro = gyro
            )
            return sample
        }

        val deltaUs = timestamp - state.timestampUs

        if (deltaUs <= 0L) {
            return sample
        }

        val dt = deltaUs / 1_000_000.0

        val accelAlpha = alpha(accelCutoffHz, dt)
        val gyroAlpha = alpha(gyroCutoffHz, dt)

        for (i in 0..2) {
            state.accel[i] += accelAlpha *
                    (accel[i] - state.accel[i])

            state.gyro[i] += gyroAlpha *
                    (gyro[i] - state.gyro[i])
        }

        state.timestampUs = timestamp

        return sample.copy(
            accelX = state.accel[0].toRawShort(),
            accelY = state.accel[1].toRawShort(),
            accelZ = state.accel[2].toRawShort(),

            gyroX = state.gyro[0].toRawShort(),
            gyroY = state.gyro[1].toRawShort(),
            gyroZ = state.gyro[2].toRawShort()
        )
    }

    private fun alpha(cutoffHz: Double, dt: Double): Double =
        1.0 - exp(-2.0 * PI * cutoffHz * dt)

    private fun Double.toRawShort(): Short =
        roundToInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()

    fun reset() {
        states.clear()
    }

    fun reset(deviceId: String) {
        states.remove(deviceId)
    }
}