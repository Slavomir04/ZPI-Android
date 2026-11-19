package com.example.zpi_android.domain.exercise

import com.example.zpi_android.data.ImuData
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

data class ExerciseData(
    val id: String,
    val exerciseId: String,
    val imuSamples: List<ImuData> = emptyList(),
    val chartSettings: ChartSettings? = null,
    val createdAt: Instant = Clock.System.now(),
    val updatedAt: Instant = createdAt,
)
