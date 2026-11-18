package com.example.zpi_android.domain.exercise

import kotlin.time.Instant

/** An exercise without its template steps, devices and DATA record, for history lists and statistics. */
data class ExerciseHistoryItem(
    val id: String,
    val name: String,
    val templateId: String,
    val startedAt: Instant,
    val status: Exercise.Status,
    val result: ExerciseResult?,
)

data class ExerciseHistoryPage(
    val items: List<ExerciseHistoryItem>,
    val hasMore: Boolean,
)

data class ExerciseHistoryCounts(
    val total: Int,
    val thisWeek: Int,
)
