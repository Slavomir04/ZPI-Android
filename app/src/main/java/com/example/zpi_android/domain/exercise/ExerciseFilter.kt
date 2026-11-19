package com.example.zpi_android.domain.exercise

import kotlin.time.Instant

/**
 * Filters exercises using AND conditions
 * and specifies the result ordering.
 * Null values disable the corresponding filter.
 *
 * @property nameContains Name pattern. Use % as a wildcard
 * to match any prefix or suffix.
 * @property statuses Accepted exercise statuses (OR condition).
 * An empty set accepts every status.
 * @property templateId Matches the specified exercise template.
 * @property createdFrom Minimum creation timestamp (inclusive).
 * @property createdBefore Maximum creation timestamp (exclusive).
 * @property startedFrom Minimum start timestamp (inclusive).
 * @property startedBefore Maximum start timestamp (exclusive).
 * @property endedFrom Minimum end timestamp (inclusive).
 * @property endedBefore Maximum end timestamp (exclusive).
 * End-date filters exclude exercises without an end timestamp.
 * @property minCountedSets Minimum recorded set count (inclusive).
 * @property maxCountedSets Maximum recorded set count (inclusive).
 * @property sortBy Field used to sort the results.
 * @property sortAscending True for ascending order,
 * false for descending order.
 */
data class ExerciseFilter(
    val nameContains: String? = null,
    val statuses: Set<Exercise.Status> = emptySet(),
    val templateId: String? = null,

    val createdFrom: Instant? = null,
    val createdBefore: Instant? = null,

    val startedFrom: Instant? = null,
    val startedBefore: Instant? = null,

    val endedFrom: Instant? = null,
    val endedBefore: Instant? = null,

    val minCountedSets: Int? = null,
    val maxCountedSets: Int? = null,

    val sortBy: SortBy = SortBy.STARTED_AT,
    val sortAscending: Boolean = false
) {
    enum class SortBy {
        NAME,
        STATUS,
        TEMPLATE_ID,
        CREATED_AT,
        UPDATED_AT,
        STARTED_AT,
        ENDED_AT,
        COUNTED_SETS
    }
}
