package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.data.powersync.powerSyncJson
import com.example.zpi_android.domain.exercise.ExerciseResult

internal object ExerciseResultCodec {
    fun encode(result: ExerciseResult?): String? =
        result?.let { powerSyncJson.encodeToString(it) }

    fun decode(value: String?): ExerciseResult? =
        value?.let { powerSyncJson.decodeFromString<ExerciseResult>(it) }
}
