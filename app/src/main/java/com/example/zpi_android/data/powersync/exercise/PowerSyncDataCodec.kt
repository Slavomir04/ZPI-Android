package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.domain.exercise.ChartSettings
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseStep
import com.example.zpi_android.data.ImuData
import kotlinx.serialization.json.Json

internal class PowerSyncDataCodec {
    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
        coerceInputValues = false
        allowSpecialFloatingPointValues = false
    }

    fun imuSamplesToJson(value: List<ImuData>): String = json.encodeToString(value)

    fun jsonToImuSamples(value: String): List<ImuData> = json.decodeFromString(value)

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
