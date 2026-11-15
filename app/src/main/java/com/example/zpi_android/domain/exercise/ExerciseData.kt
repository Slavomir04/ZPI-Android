package com.example.zpi_android.domain.exercise

import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Dane ćwiczenia – osobna tabela DATA (1:1 z EXERCISE), większa od wyniku, więc wczytywana tylko tam,
 * gdzie jest potrzebna (ekran podsumowania).
 *
 * Zasada przechowywania: w wyniku ([Exercise.result]) są agregaty do list i statystyk, a tu – punkty wykresów
 * serii. Surowych próbek IMU nie zapisujemy.
 *
 * @property charts punkty wykresów serii (kolumna `imu_samples`); puste = brak wykresów
 *   (starsze ćwiczenie – wykresy rysują się wtedy ze śladów zapisanych w wyniku)
 * @property chartSettings ustawienia wykresów (kolumna `chart_settings`, nieużywane)
 */
@OptIn(ExperimentalTime::class)
data class ExerciseData(
    val charts: ExerciseCharts = ExerciseCharts(),
    val chartSettings: ChartSettings? = null,
    val createdAt: Instant = Clock.System.now(),
    val updatedAt: Instant = createdAt,
)
