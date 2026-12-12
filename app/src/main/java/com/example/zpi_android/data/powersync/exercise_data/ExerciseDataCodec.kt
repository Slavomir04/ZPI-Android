package com.example.zpi_android.data.powersync.exercise_data

import com.example.zpi_android.data.powersync.powerSyncJson
import com.example.zpi_android.domain.exercise.ChartSettings
import com.example.zpi_android.domain.exercise.ExerciseCharts
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

internal object ExerciseDataCodec {
    fun chartsToJson(value: ExerciseCharts): String = powerSyncJson.encodeToString(value)

    /** Older cached rows may have no charts column value or a JSON array of raw samples. */
    fun jsonToCharts(value: String?): ExerciseCharts {
        val element = value?.let(powerSyncJson::parseToJsonElement)
        return if (element is JsonObject) {
            powerSyncJson.decodeFromJsonElement<ExerciseCharts>(element)
        } else {
            ExerciseCharts()
        }
    }

    fun chartSettingsToJson(value: ChartSettings?): String? =
        value?.let { powerSyncJson.encodeToString(it) }

    fun jsonToChartSettings(value: String?): ChartSettings? =
        value?.let { powerSyncJson.decodeFromString<ChartSettings>(it) }
}
