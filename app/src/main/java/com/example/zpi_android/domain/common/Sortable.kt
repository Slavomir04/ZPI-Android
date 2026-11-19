package com.example.zpi_android.domain.common

interface Sortable<out Column> {
    val column: Column
    val ascending: Boolean
}

data class SortOrder<out Column>(
    override val column: Column,
    override val ascending: Boolean,
) : Sortable<Column>
