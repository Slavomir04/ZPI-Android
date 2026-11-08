package com.example.zpi_android.ui.exercise.setup

import com.example.zpi_android.data.ImuData
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Rozpoznaje, którym modułem użytkownik potrząsnął – zamiennik przycisku, którego firmware nie ma.
 *
 * Dla każdej próbki liczymy, jak bardzo długość wektora przyspieszenia odbiega od 1 g (w bezruchu = 0,
 * niezależnie od orientacji modułu). Potrząśnięcie to co najmniej [minSamples] próbek z odchyleniem
 * powyżej [thresholdG] w oknie [windowMs]. Zwykłe przełożenie modułu ręką zostaje poniżej progu,
 * a energiczne potrząśnięcie przekracza go wielokrotnie. Po wykryciu moduł ma [cooldownMs] przerwy,
 * żeby jedno potrząśnięcie nie zgłaszało się kilka razy.
 *
 * Czas bierzemy z zegara telefonu ([ImuData.receptionTimestampUs]) – wystarcza do okna rzędu pół sekundy.
 * Klasa nie jest wątkowo bezpieczna: wywołuj [onSample] z jednego wątku.
 */
class ShakeDetector(
    private val thresholdG: Double = 0.8,
    private val minSamples: Int = 4,
    private val windowMs: Long = 500,
    private val cooldownMs: Long = 1_500,
) {
    init {
        require(thresholdG > 0.0 && minSamples > 0 && windowMs > 0 && cooldownMs >= 0)
    }

    private class DeviceWindow {
        val strongSamplesUs = ArrayDeque<Long>()
        var lastShakeUs = Long.MIN_VALUE / 2
    }

    private val devices = HashMap<String, DeviceWindow>()

    /** Przetwarza próbkę; zwraca id modułu, gdy właśnie wykryto nim potrząśnięcie, w przeciwnym razie `null`. */
    fun onSample(sample: ImuData): String? {
        val deviationG = sample.gravityDeviationG() ?: return null
        val now = sample.receptionTimestampUs
        val window = devices.getOrPut(sample.deviceId) { DeviceWindow() }
        if (now - window.lastShakeUs < cooldownMs * 1_000) return null

        if (deviationG >= thresholdG) window.strongSamplesUs.addLast(now)
        while (window.strongSamplesUs.isNotEmpty() && now - window.strongSamplesUs.first() > windowMs * 1_000) {
            window.strongSamplesUs.removeFirst()
        }
        if (window.strongSamplesUs.size < minSamples) return null

        window.strongSamplesUs.clear()
        window.lastShakeUs = now
        return sample.deviceId
    }

    /** Zapomina historię (np. po zmianie listy modułów). */
    fun reset() = devices.clear()
}

/**
 * |‖a‖ − 1 g| w g na podstawie kodu zakresu BMI270; `null`, gdy zakres nieznany.
 * Kody: 0 = ±2 g, 1 = ±4 g, 2 = ±8 g, 3 = ±16 g.
 */
internal fun ImuData.gravityDeviationG(): Double? {
    val lsbPerG = when (accelRangeRaw) {
        0 -> 16_384.0
        1 -> 8_192.0
        2 -> 4_096.0
        3 -> 2_048.0
        else -> return null
    }
    val x = accelX / lsbPerG
    val y = accelY / lsbPerG
    val z = accelZ / lsbPerG
    return abs(sqrt(x * x + y * y + z * z) - 1.0)
}
