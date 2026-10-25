package com.example.zpi_android.domain.exercise

import com.example.zpi_android.data.ImuData
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
data class ExerciseData(
    val imuSamples: List<ImuData> = emptyList(),
    val chartSettings: ChartSettings? = null,
    val createdAt: Instant = Clock.System.now(),
    val updatedAt: Instant = createdAt,
)
