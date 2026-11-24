package com.example.zpi_android.domain.common

data class PageRequest(
    val limit: Int = 20,
    val offset: Int = 0,
) {
    init {
        require(limit > 0) { "Page limit must be positive" }
        require(offset >= 0) { "Page offset must not be negative" }
    }
}
