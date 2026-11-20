package com.example.zpi_android.domain.device

/**
 * Filters devices using AND conditions
 * and specifies the result ordering.
 * Null filter values impose no restrictions.
 *
 * @property nameContains Name pattern. Use % as a wildcard
 * to match any prefix or suffix.
 * @property firmwareVersion Matches the entire firmware version exactly.
 * @property sortBy Field used to sort the results.
 * @property sortAscending True for ascending order,
 * false for descending order.
 */
data class DeviceFilter(
    val nameContains: String? = null,
    val firmwareVersion: String? = null,

    val sortBy: SortBy = SortBy.NAME,
    val sortAscending: Boolean = true
) {
    enum class SortBy {
        NAME,
        FIRMWARE_VERSION
    }
}

