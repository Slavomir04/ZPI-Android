package com.example.zpi_android.domain.pagination

/**
 * A result window and metadata for all items matching the same search.
 * [offset] counts skipped items; use multiples of [limit] for numbered pages.
 * [pageNumber] is one-based, including for empty pages; [totalPages] is zero for an empty search.
 * Remaining counts describe results after this window, excluding skipped and returned items.
 */
data class Page<out T : List<*>>(
    val items: T,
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
