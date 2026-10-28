package com.example.zpi_android.domain.module.movement

import com.example.zpi_android.data.ImuData
import kotlin.math.max

/**
 * Uproszczony przebieg przyspieszenia ruchu do wykresu w podsumowaniu serii.
 *
 * Z próbek 100 Hz robi jedną wartość na przedział `intervalMs` (maksimum w przedziale – szczyty powtórzeń nie giną).
 * Minuta serii z dwoma modułami to ~1200 liczb zamiast 12 000 surowych próbek.
 * Czas liczony od pierwszej próbki danego modułu w serii (moduły nadają od startu serii, więc osie się pokrywają).
 */
object AccelerationTrace {
    /** Domyślna długość przedziału przebiegu (ms). */
    const val DEFAULT_INTERVAL_MS = 100

    /**
     * Liczy przebieg każdego modułu z próbek [samples]: maksimum przyspieszenia w kolejnych przedziałach [intervalMs] ms.
     * @return przebieg dla każdego modułu (lista wartości m/s²).
     */
    fun build(samples: List<ImuData>, intervalMs: Int = DEFAULT_INTERVAL_MS): Map<String, List<Float>> =
        samples.byDeviceInTimeOrder().mapValues { (_, deviceSamples) ->
            val signal = MotionSignal()
            val buckets = ArrayList<Float>()
            var origin: Long? = null
            for (sample in deviceSamples) {
                val time = signal.addIfNewer(sample) ?: continue
                val start = origin ?: time.also { origin = it }
                val index = ((time - start) / 1_000 / intervalMs).toInt()
                while (buckets.size <= index) buckets += 0f
                buckets[index] = max(buckets[index], signal.value)
            }
            buckets
        }

    /** Maksimum z kilku modułów w każdym przedziale (ćwiczenie bez symetrii). */
    fun combine(traces: Collection<List<Float>>): List<Float> {
        val length = traces.maxOfOrNull { it.size } ?: 0
        return List(length) { index -> traces.maxOf { it.getOrElse(index) { 0f } } }
    }
}
