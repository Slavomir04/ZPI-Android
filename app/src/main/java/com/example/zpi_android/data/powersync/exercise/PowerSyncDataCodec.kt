package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.domain.exercise.ChartSettings
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseStep
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

internal class PowerSyncDataCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        coerceInputValues = false
        allowSpecialFloatingPointValues = false
    }

    fun chartsToJson(value: ExerciseCharts): String = json.encodeToString(value)

    /** Rows saved before charts replaced raw samples hold a JSON array; they are read as no charts. */
    fun jsonToCharts(value: String): ExerciseCharts {
        val element = json.parseToJsonElement(value)
        return if (element is JsonObject) json.decodeFromJsonElement<ExerciseCharts>(element) else ExerciseCharts()
    }

    fun chartSettingsToJson(value: ChartSettings?): String? =
        value?.let { json.encodeToString(it) }

    fun jsonToChartSettings(value: String?): ChartSettings? =
        value?.let { json.decodeFromString<ChartSettings>(it) }

    fun exerciseResultToJson(value: ExerciseResult?): String? =
        value?.let { json.encodeToString(it) }

    fun jsonToExerciseResult(value: String?): ExerciseResult? =
        value?.let { json.decodeFromString<ExerciseResult>(it) }

    fun exerciseStepsToJson(value: List<ExerciseStep>): String =
        json.encodeToString(value)

    fun jsonToExerciseSteps(value: String): List<ExerciseStep> =
        json.decodeFromString<List<ExerciseStep>>(value)
}
