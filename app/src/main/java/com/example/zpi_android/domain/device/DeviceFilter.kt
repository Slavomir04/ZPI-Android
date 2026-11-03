package com.example.zpi_android.domain.device

/**
 * Filters combined with AND; null fields do not restrict results.
 * [nameContains] is a literal substring matched case-insensitively for ASCII characters.
 * [firmwareVersion] matches the entire version exactly.
 */
data class DeviceFilter(
    val nameContains: String? = null,
    val firmwareVersion: String? = null,
)
