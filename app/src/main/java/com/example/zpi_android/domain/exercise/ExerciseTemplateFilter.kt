package com.example.zpi_android.domain.exercise

/**
 * Filters combined with AND; null fields do not restrict results.
 * [nameContains] is a literal substring matched case-insensitively for ASCII characters.
 * [appVersion] accepts templates with no minimum version or a minimum not exceeding the supplied version.
 * All required active devices must belong to [availableDeviceIds]; templates without requirements also match.
 * An empty [availableDeviceIds] set accepts only templates without required active devices.
 */
data class ExerciseTemplateFilter(
    val nameContains: String? = null,
    val appVersion: Int? = null,
    val availableDeviceIds: Set<String>? = null,
)
