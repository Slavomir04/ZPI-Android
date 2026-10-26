package com.example.zpi_android.domain.module.movement

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule
import kotlin.math.max

/** Stan modułu dynamiki: bieżące i maksymalne przyspieszenie liniowe w serii (m/s²). */
data class DynamicsState(
    val currentAcceleration: Float = 0f,
    val peakAcceleration: Float = 0f,
)

/**
 * Bazowy wskaźnik dynamiki ruchu: wygładzone przyspieszenie liniowe.
 * Przy kilku modułach pokazuje najwyższą wartość spośród nich.
 */
class DynamicsModule : IModule<ImuData, DynamicsState> {

    private val signals = HashMap<String, MotionSignal>()
    private var state = DynamicsState()

    override fun update(data: List<ImuData>): DynamicsState {
        if (data.isEmpty()) return state
        for ((deviceId, samples) in data.byDeviceInTimeOrder()) {
            val signal = signals.getOrPut(deviceId) { MotionSignal() }
            samples.forEach { signal.addIfNewer(it) }
        }
        val current = signals.values.maxOf { it.value }
        state = DynamicsState(currentAcceleration = current, peakAcceleration = max(state.peakAcceleration, current))
        return state
    }

    override fun getState(): DynamicsState = state

    override fun reset(): DynamicsState {
        signals.clear()
        state = DynamicsState()
        return state
    }
}
