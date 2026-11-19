package com.example.zpi_android.domain.common

/**
 * Represents a paginated search result with pagination metadata.
 *
 * @param T Type of returned items.
 * @property items Items returned for the current page.
 * @property limit Maximum number of items per page.
 * @property offset Number of matching items skipped.
 * @property totalItems Total number of matching items across all pages.
 */
data class Page<out T>(
    val items: List<T>,
    val limit: Int,
    val offset: Int,
    val totalItems: Long,
) {
    init {
        require(limit > 0) { "Page limit must be positive" }
        require(offset >= 0) { "Page offset must not be negative" }
        require(totalItems >= 0) { "Page totalItems must not be negative" }
        require(items.size <= limit) { "Page items must not exceed limit" }
        require(items.size.toLong() <= (totalItems - offset).coerceAtLeast(0)) {
            "Page items must not exceed the remaining search results"
        }
    }

    val itemCount: Int get() = items.size
    val pageNumber: Long get() = offset.toLong() / limit + 1
    val totalPages: Long get() = pagesFor(totalItems)
    val remainingItems: Long get() = (totalItems - offset - itemCount).coerceAtLeast(0)
    val remainingPages: Long get() = pagesFor(remainingItems)
    val hasNext: Boolean get() = remainingItems > 0
    val hasPrevious: Boolean get() = offset > 0 && totalItems > 0

    private fun pagesFor(count: Long): Long = count / limit + if (count % limit == 0L) 0 else 1
}
