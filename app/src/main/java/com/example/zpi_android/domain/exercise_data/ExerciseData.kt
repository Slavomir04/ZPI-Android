package com.example.zpi_android.domain.exercise

import kotlin.time.Clock
import kotlin.time.Instant

data class ExerciseData(
    val id: String,
    val exerciseId: String,
    val charts: ExerciseCharts = ExerciseCharts(),
    val chartSettings: ChartSettings? = null,
    val createdAt: Instant = Clock.System.now(),
    val updatedAt: Instant = createdAt,
)
