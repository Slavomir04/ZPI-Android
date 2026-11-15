package com.example.zpi_android.domain.exercise

import kotlinx.serialization.Serializable

/**
 * Dane do wykresów ćwiczenia – zapisywane w DATA (kolumna `imu_samples`), a nie w wyniku ([ExerciseResult]).
 *
 * Zamiast surowych próbek IMU (≈234 B na próbkę) trzymamy tylko punkty potrzebne do narysowania wykresów,
 * wybrane algorytmem Ramera–Douglasa–Peuckera: gęsto tam, gdzie przebieg szybko się zmienia, rzadko na prostych
 * odcinkach. Wynik zostaje mały (listy, statystyki), a wykresy wczytuje tylko ekran podsumowania.
 *
 * Wszystkie pola mają wartości domyślne – nowe pola można dodawać bez psucia odczytu starszych danych.
 *
 * @property formatVersion wersja formatu (na przyszłe zmiany)
 * @property sets wykresy kolejnych serii
 */
@Serializable
data class ExerciseCharts(
    val formatVersion: Int = FORMAT_VERSION,
    val sets: List<SetCharts> = emptyList(),
) {
    /** Wykresy serii o numerze [setNumber] albo `null`. */
    fun forSet(setNumber: Int): SetCharts? = sets.firstOrNull { it.setNumber == setNumber }

    /** Kopia z podmienionymi (albo dodanymi) wykresami serii [set]. */
    fun withSet(set: SetCharts): ExerciseCharts =
        copy(sets = (sets.filterNot { it.setNumber == set.setNumber } + set).sortedBy { it.setNumber })

    /** Wersja formatu. */
    companion object {
        /** Bieżąca wersja formatu. */
        const val FORMAT_VERSION = 1
    }
}

/**
 * Wykresy jednej serii. Czas liczony od startu zegara serii (koniec kalibracji).
 *
 * @property setNumber numer serii, od 1
 * @property velocity prędkość pionowa (m/s, w górę dodatnia) – seria [ChartKeys.VELOCITY]
 * @property acceleration przyspieszenie ruchu bez grawitacji (m/s²) – [ChartKeys.COMBINED] albo [ChartKeys.LEFT] i [ChartKeys.RIGHT]
 */
@Serializable
data class SetCharts(
    val setNumber: Int,
    val velocity: ChartData? = null,
    val acceleration: ChartData? = null,
)

/**
 * Punkty jednego wykresu: wspólna oś czasu i jedna albo kilka serii wartości (np. lewa i prawa strona).
 *
 * @property timesMs czas punktów (ms od startu serii), rosnąco
 * @property series wartości w tych samych chwilach
 */
@Serializable
data class ChartData(
    val timesMs: List<Int> = emptyList(),
    val series: List<ChartValues> = emptyList(),
) {
    /** Czy da się narysować: co najmniej dwa punkty i wszystkie serie tej samej długości co oś czasu. */
    val isDrawable: Boolean
        get() = timesMs.size >= 2 && series.isNotEmpty() && series.all { it.values.size == timesMs.size }

    /** Wartości serii o kluczu [key] albo `null`. */
    fun valuesOf(key: String): List<Float>? = series.firstOrNull { it.key == key }?.values
}

/**
 * Wartości jednej serii wykresu.
 *
 * @property key rodzaj serii – patrz [ChartKeys]
 * @property values wartości w chwilach [ChartData.timesMs]
 */
@Serializable
data class ChartValues(
    val key: String,
    val values: List<Float> = emptyList(),
)

/** Klucze serii w [ChartData]. */
object ChartKeys {
    /** Prędkość pionowa. */
    const val VELOCITY = "velocity"
    /** Przyspieszenie – jeden przebieg (bez symetrii; maksimum z modułów). */
    const val COMBINED = "combined"
    /** Przyspieszenie lewego modułu. */
    const val LEFT = "left"
    /** Przyspieszenie prawego modułu. */
    const val RIGHT = "right"
}
