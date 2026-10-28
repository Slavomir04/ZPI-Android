package com.example.zpi_android.domain.module.timing

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.movement.ControllerClock

/**
 * Powiązanie czasowe strumieni z kilku modułów GIMU.
 *
 * Każdy moduł ma własny zegar (`controllerTimestampUs`, 32-bit µs od włączenia zasilania), więc znaczników
 * z dwóch modułów nie wolno porównywać wprost. Telefon dopisuje do każdej próbki chwilę odbioru
 * (`receptionTimestampUs`), ale ta jest zaszumiona opóźnieniem BLE (kilka–kilkadziesiąt ms, paczkami).
 *
 * Rozwiązanie: dla każdego modułu szacujemy przesunięcie `zegar telefonu − zegar modułu` jako **minimum**
 * różnicy z ostatnich [windowSeconds] s. Minimum odpowiada próbce dostarczonej najszybciej, więc odcina
 * opóźnienie transmisji, a okno przesuwne nadąża za powolnym rozjeżdżaniem się kwarców.
 * Wynik [alignedTimeMicros] to chwila pomiaru wyrażona w zegarze telefonu – wspólna dla wszystkich modułów.
 *
 * Do użycia w modułach analizy, które porównują strony (symetria): próbki lewego i prawego modułu
 * o zbliżonym czasie wyrównanym pochodzą z tej samej chwili ruchu.
 */
class DeviceClockAligner(private val windowSeconds: Int = 10) {

    private class DeviceTrack {
        val clock = ControllerClock()
        /** Minimum (odbiór − zegar modułu) w kolejnych sekundach odbioru: indeks sekundy → minimum. */
        val buckets = ArrayDeque<LongArray>()
        var offsetMicros = Long.MAX_VALUE
    }

    private val tracks = HashMap<String, DeviceTrack>()

    /** Uwzględnia próbkę w estymacie i zwraca czas jej pomiaru w zegarze telefonu (µs). */
    fun alignedTimeMicros(sample: ImuData): Long {
        val track = tracks.getOrPut(sample.deviceId) { DeviceTrack() }
        val controllerUs = track.clock.unwrap(sample.controllerTimestampUs)
        val difference = sample.receptionTimestampUs - controllerUs
        val second = sample.receptionTimestampUs / MICROS_PER_SECOND

        val last = track.buckets.lastOrNull()
        if (last != null && last[0] == second) {
            if (difference < last[1]) last[1] = difference
        } else {
            track.buckets.addLast(longArrayOf(second, difference))
        }
        while (track.buckets.isNotEmpty() && track.buckets.first()[0] <= second - windowSeconds) track.buckets.removeFirst()
        track.offsetMicros = track.buckets.minOf { it[1] }
        return controllerUs + track.offsetMicros
    }

    /** Bieżące przesunięcie zegara modułu względem telefonu albo `null`, gdy nie było jeszcze próbek. */
    fun offsetMicros(deviceId: String): Long? = tracks[deviceId]?.offsetMicros?.takeIf { it != Long.MAX_VALUE }

    /** Zapomina estymatę jednego modułu albo – przy `null` – wszystkich. */
    fun reset(deviceId: String? = null) {
        if (deviceId == null) tracks.clear() else tracks.remove(deviceId)
    }

    private companion object {
        const val MICROS_PER_SECOND = 1_000_000L
    }
}
