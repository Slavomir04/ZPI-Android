package com.example.zpi_android.domain.exercise

/**
 * Filters exercise templates using AND conditions
 * and specifies the result ordering.
 * Null values disable the corresponding filter.
 *
 * @property nameContains Name pattern. Use % as a wildcard
 * to match any prefix or suffix.
 * @property minAppVersion Maximum supported minimum app version.
 * @property availableDeviceIds Set of available devices.
 * A template matches only if all its required devices
 * are contained in this set. An empty set matches
 * templates requiring no devices.
 * @property sortBy Field used to sort the results.
 * @property sortAscending True for ascending order,
 * false for descending order.
 */
data class ExerciseTemplateFilter(
    val nameContains: String? = null,
    val minAppVersion: Int? = null,
    val availableDeviceIds: Set<String>? = null,

    val sortBy: SortBy = SortBy.UPDATED_AT,
    val sortAscending: Boolean = true
){
    enum class SortBy{
        NAME,
        UPDATED_AT,
        CREATED_AT
    }
}
