package com.example.zpi_android.domain.exercise

import kotlinx.serialization.Serializable

@Serializable
data class ChartSettings(
    val xLabel: String,
    val yLabel: String
)
