package com.example.zpi_android.domain.exercise

import kotlin.time.Clock
import kotlin.time.Instant

data class Exercise(
    val id: String? = null,
    val name: String,
    val description: String? = null,
    val templateId: String,
    val result: ExerciseResult? = null,
    val status: Status,
    val createdAt: Instant = Clock.System.now(),
    val updatedAt: Instant = createdAt,
    val startedAt: Instant = createdAt,
    val endedAt: Instant? = null,
    val countedSets: Int = result?.sets?.size ?: 0,
){
    enum class Status{
        CREATED,
        IN_PROGRESS,
        FINISHED,
        CANCELED
    }
}
