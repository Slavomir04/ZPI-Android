package com.example.zpi_android.domain.common

data class Sortable<out Column>(
    val column: Column,
    val ascending: Boolean,
)
