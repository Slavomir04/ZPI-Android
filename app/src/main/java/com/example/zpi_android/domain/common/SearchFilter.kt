package com.example.zpi_android.domain.common

interface SearchFilter<out Condition, out Column> {
    val where: FilterExpression<Condition>
    val sort: Sortable<Column>
}
