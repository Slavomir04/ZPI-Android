package com.example.zpi_android.domain.exercise

import kotlin.time.Instant

/**
 * Filters combined with AND; an empty [statuses] set accepts every status.
 * [nameContains] is a literal substring matched case-insensitively for ASCII characters.
 * Creation dates use millisecond precision, including [createdFrom] and excluding [createdBefore].
 */
data class ExerciseFilter(
    val nameContains: String? = null,
    val statuses: Set<Exercise.Status> = emptySet(),
    val templateId: String? = null,
    val createdFrom: Instant? = null,
    val createdBefore: Instant? = null,
)
