package com.example.zpi_android.domain.module.movement

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule

/** Stan licznika powtórzeń. */
data class RepCountState(
    val count: Int = 0,
    val isMoving: Boolean = false,
)

/**
 * Bazowy licznik powtórzeń: jedno powtórzenie = jeden „zryw ruchu” zakończony krótkim bezruchem.
 *
 * Histereza: ruch zaczyna się, gdy sygnał przekroczy [movementThreshold], a kończy, gdy przez
 * co najmniej [minRestMillis] utrzymuje się poniżej [restThreshold]. Zryw krótszy niż
 * [minMovementMillis] jest ignorowany (drgania, poprawienie chwytu).
 * Przy kilku modułach wynikiem jest najwyższy licznik (np. czujnik na lewym i prawym nadgarstku).
 */
class RepCounterModule(
    private val movementThreshold: Float = 2.0f,
    private val restThreshold: Float = 0.6f,
    private val minRestMillis: Long = 250,
    private val minMovementMillis: Long = 400,
) : IModule<ImuData, RepCountState> {

    private class DeviceReps {
        val signal = MotionSignal()
        var isMoving = false
        var movementStartMicros = 0L
        var restStartMicros: Long? = null
        var count = 0
    }

    private val devices = HashMap<String, DeviceReps>()
    private var state = RepCountState()

    override fun update(data: List<ImuData>): RepCountState {
        if (data.isEmpty()) return state
        for ((deviceId, samples) in data.byDeviceInTimeOrder()) {
            val device = devices.getOrPut(deviceId) { DeviceReps() }
            for (sample in samples) {
                val time = device.signal.addIfNewer(sample) ?: continue
                process(device, device.signal.value, time)
            }
        }
        state = RepCountState(
            count = devices.values.maxOf { it.count },
            isMoving = devices.values.any { it.isMoving },
        )
        return state
    }

    private fun process(device: DeviceReps, value: Float, timeMicros: Long) {
        if (!device.isMoving) {
            if (value > movementThreshold) {
                device.isMoving = true
                device.movementStartMicros = timeMicros
                device.restStartMicros = null
            }
            return
        }
        if (value >= restThreshold) {
            device.restStartMicros = null
            return
        }
        val restStart = device.restStartMicros ?: timeMicros.also { device.restStartMicros = it }
        if (timeMicros - restStart >= minRestMillis * 1_000) {
            if (restStart - device.movementStartMicros >= minMovementMillis * 1_000) device.count++
            device.isMoving = false
            device.restStartMicros = null
        }
    }

    override fun getState(): RepCountState = state

    override fun reset(): RepCountState {
        devices.clear()
        state = RepCountState()
        return state
    }
}
