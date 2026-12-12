package com.example.zpi_android.data.powersync.template

import com.example.zpi_android.data.powersync.powerSyncJson
import com.example.zpi_android.domain.exercise.ExerciseStep

internal object ExerciseTemplateCodec {
    fun encode(steps: List<ExerciseStep>): String = powerSyncJson.encodeToString(steps)

    fun decode(value: String): List<ExerciseStep> = powerSyncJson.decodeFromString(value)
}
