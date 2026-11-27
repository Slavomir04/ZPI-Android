package com.example.zpi_android.data.powersync.exercise_data

import com.example.zpi_android.domain.exercise.ExerciseData
import kotlin.time.Instant

internal fun DataEntity.toDomain(): ExerciseData = ExerciseData(
    id = id,
    exerciseId = exerciseId,
    charts = ExerciseDataCodec.jsonToCharts(charts),
    chartSettings = ExerciseDataCodec.jsonToChartSettings(chartSettings),
    createdAt = Instant.fromEpochMilliseconds(createdAt),
    updatedAt = Instant.fromEpochMilliseconds(updatedAt),
)
