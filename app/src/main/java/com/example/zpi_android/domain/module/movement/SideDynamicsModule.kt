package com.example.zpi_android.domain.module.movement

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.module.IModule
import kotlin.math.max

/**
 * Przyspieszenie ruchu osobno dla lewego i prawego modułu (słupki „Lewe / Prawe” w trybie symetrii).
 *
 * Wielkość fizyczna (ta sama co na speedometrze): przyspieszenie liniowe |‖a‖ − g| w m/s², czyli długość
 * wektora przyspieszenia **bez składowej grawitacyjnej**, wygładzone filtrem wykładniczym. Obie strony liczone
 * identycznie (każdy moduł kalibruje się na własnej grawitacji), więc wartości są porównywalne na wspólnej skali.
 */
data class SideDynamicsState(
    /** Bieżące przyspieszenie lewego modułu (m/s²). */
    val left: Float = 0f,
    /** Bieżące przyspieszenie prawego modułu (m/s²). */
    val right: Float = 0f,
    /** Najwyższe przyspieszenie lewego modułu w serii (m/s²). */
    val peakLeft: Float = 0f,
    /** Najwyższe przyspieszenie prawego modułu w serii (m/s²). */
    val peakRight: Float = 0f,
)

/** Liczy [SideDynamicsState] z próbek modułów przypisanych do lewej i prawej strony. */
class SideDynamicsModule(private val assignment: SideAssignment) : IModule<ImuData, SideDynamicsState> {

    private val left = MotionSignal()
    private val right = MotionSignal()
    private var state = SideDynamicsState()

    override fun update(data: List<ImuData>): SideDynamicsState {
        if (data.isEmpty()) return state
        for ((deviceId, samples) in data.byDeviceInTimeOrder()) {
            val signal = when (deviceId) {
                assignment.leftDeviceId -> left
                assignment.rightDeviceId -> right
                else -> continue
            }
            samples.forEach { signal.addIfNewer(it) }
        }
        state = SideDynamicsState(
            left = left.value,
            right = right.value,
            peakLeft = max(state.peakLeft, left.value),
            peakRight = max(state.peakRight, right.value),
        )
        return state
    }

    override fun getState(): SideDynamicsState = state

    override fun reset(): SideDynamicsState {
        state = SideDynamicsState()
        return state
    }
}
