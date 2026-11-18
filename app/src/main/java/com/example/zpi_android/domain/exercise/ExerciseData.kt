package com.example.zpi_android.domain.exercise

import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
data class ExerciseData(
    val charts: ExerciseCharts = ExerciseCharts(),
    val chartSettings: ChartSettings? = null,
    val createdAt: Instant = Clock.System.now(),
    val updatedAt: Instant = createdAt,
)
