package com.example.zpi_android.domain.exercise

import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
data class Exercise @OptIn(ExperimentalTime::class) constructor(
    val id: String? = null,
    val name: String,
    val description: String? = null,
    val exerciseTemplate: ExerciseTemplate,
    val data: ExerciseData? = null,
    /**
     * Wyniki analizy i korekty (serie, powtórzenia, symetria) – kolumna EXERCISE.result_json.
     * `null`, gdy ćwiczenie zapisano bez wyniku.
     */
    val result: ExerciseResult? = null,
    val status: Status,
    val createdAt: Instant = Clock.System.now(),
    val updatedAt: Instant = createdAt,
){
    enum class Status{
        CREATED,
        IN_PROGRESS,
        FINISHED,
        CANCELED
    }
}
