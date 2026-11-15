package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.domain.exercise.ChartSettings
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseStep
import kotlinx.serialization.json.Json

internal class PowerSyncDataCodec {
    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
        coerceInputValues = false
        allowSpecialFloatingPointValues = false
    }

    fun chartSettingsToJson(value: ChartSettings?): String? =
        value?.let { json.encodeToString(it) }

    fun jsonToChartSettings(value: String?): ChartSettings? =
        value?.let { json.decodeFromString<ChartSettings>(it) }

    fun chartsToJson(value: ExerciseCharts): String = json.encodeToString(value)

    /**
     * Odczyt kolumny `imu_samples`. Wykresy są pomocnicze, więc nic tu nie blokuje odczytu ćwiczenia:
     * stara tablica surowych próbek (`[...]`) albo JSON nieznanego formatu = brak wykresów.
     */
    fun jsonToCharts(value: String?): ExerciseCharts {
        val text = value?.trim().orEmpty()
        if (!text.startsWith("{")) return ExerciseCharts()
        return runCatching { json.decodeFromString<ExerciseCharts>(text) }.getOrDefault(ExerciseCharts())
    }

    fun exerciseResultToJson(value: ExerciseResult?): String? =
        value?.let { json.encodeToString(it) }

    fun jsonToExerciseResult(value: String?): ExerciseResult? =
        value?.let { json.decodeFromString<ExerciseResult>(it) }

    fun exerciseStepsToJson(value: List<ExerciseStep>): String =
        json.encodeToString(value)

    fun jsonToExerciseSteps(value: String): List<ExerciseStep> =
        json.decodeFromString<List<ExerciseStep>>(value)
}
