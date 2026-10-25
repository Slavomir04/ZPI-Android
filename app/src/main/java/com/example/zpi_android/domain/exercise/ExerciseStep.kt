package com.example.zpi_android.domain.exercise

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface ExerciseStep {
}

@Serializable
@SerialName("Stop")
data class Stop(
    val timeMillis: Int,
) : ExerciseStep

@Serializable
@SerialName("Movement")
data class Movement(
    val direction: Direction,
) : ExerciseStep
{
    enum class Direction{
        LEFT,
        RIGHT,
        UP,
        DOWN
    }
}
