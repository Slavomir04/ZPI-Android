package com.example.zpi_android.domain.module.movement

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule
import kotlin.math.max

/** Stan detektora pauz. Czasy w milisekundach, liczone z zegara urządzeń pomiarowych. */
data class PauseState(
    val isPaused: Boolean = false,
    /** Czas trwającej pauzy (0, gdy brak pauzy). */
    val currentPauseMillis: Long = 0,
    /** Czas ostatniej zakończonej pauzy. */
    val lastPauseMillis: Long = 0,
    val longestPauseMillis: Long = 0,
    /** Liczba pauz w serii – rośnie w momencie rozpoczęcia każdej pauzy. */
    val pauseCount: Int = 0,
)

/**
 * Bazowy detektor pauz: pauza = wszystkie moduły nieruchome (sygnał < [stillnessThreshold])
 * przez co najmniej [minPauseMillis]. Czas pauzy liczony jest od początku bezruchu.
 * Bezruch przed pierwszym ruchem w serii (przygotowanie do ćwiczenia) nie jest pauzą.
 */
class PauseModule(
    private val stillnessThreshold: Float = 0.6f,
    private val movementThreshold: Float = 2.0f,
    private val minPauseMillis: Long = 1_000,
) : IModule<ImuData, PauseState> {

    private class DeviceStillness {
        val signal = MotionSignal()
        var hasMoved = false
        var stillSinceMicros: Long? = null
        var lastMicros = 0L
    }

    private val devices = HashMap<String, DeviceStillness>()
    private var state = PauseState()

    override fun update(data: List<ImuData>): PauseState {
        if (data.isEmpty()) return state
        for ((deviceId, samples) in data.byDeviceInTimeOrder()) {
            val device = devices.getOrPut(deviceId) { DeviceStillness() }
            for (sample in samples) {
                val time = device.signal.addIfNewer(sample) ?: continue
                val value = device.signal.value
                if (value > movementThreshold) device.hasMoved = true
                if (value < stillnessThreshold && device.hasMoved) {
                    if (device.stillSinceMicros == null) device.stillSinceMicros = time
                } else {
                    device.stillSinceMicros = null
                }
                device.lastMicros = time
            }
        }

        // Pauza trwa tyle, ile najkrócej nieruchomy moduł (wszystkie muszą stać).
        val stillDurations = devices.values.map { device -> device.stillSinceMicros?.let { (device.lastMicros - it) / 1_000 } }
        val pauseMillis = if (stillDurations.isNotEmpty() && null !in stillDurations) stillDurations.filterNotNull().min() else null

        state = if (pauseMillis != null && pauseMillis >= minPauseMillis) {
            state.copy(
                isPaused = true,
                currentPauseMillis = pauseMillis,
                pauseCount = if (state.isPaused) state.pauseCount else state.pauseCount + 1,
                longestPauseMillis = max(state.longestPauseMillis, pauseMillis),
            )
        } else if (state.isPaused) {
            state.copy(isPaused = false, lastPauseMillis = state.currentPauseMillis, currentPauseMillis = 0)
        } else {
            state
        }
        return state
    }

    override fun getState(): PauseState = state

    override fun reset(): PauseState {
        devices.clear()
        state = PauseState()
        return state
    }
}
