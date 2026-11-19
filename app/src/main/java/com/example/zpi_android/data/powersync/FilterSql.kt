package com.example.zpi_android.data.powersync

import com.example.zpi_android.domain.common.FilterCondition
import com.example.zpi_android.domain.common.FilterExpression
import com.example.zpi_android.domain.common.SearchFilter
import com.example.zpi_android.domain.common.Sortable

internal data class FilterSql(val sql: String, val parameters: List<Any?> = emptyList())

internal fun <C> SearchFilter<C, *>.whereSql(conditionToSql: (C) -> FilterSql): FilterSql =
    where.toSql(conditionToSql)

private fun <C> FilterExpression<C>.toSql(conditionToSql: (C) -> FilterSql): FilterSql = when (this) {
    is FilterCondition -> conditionToSql(definition)
    is FilterExpression.And -> joinTerms(terms.map { it.toSql(conditionToSql) }, " AND ", "1")
    is FilterExpression.Or -> joinTerms(terms.map { it.toSql(conditionToSql) }, " OR ", "0")
    is FilterExpression.Not -> term.toSql(conditionToSql).let {
        // A nullable comparison does not match. Its negation should match.
        FilterSql("NOT COALESCE((${it.sql}), 0)", it.parameters)
    }
}

private fun joinTerms(terms: List<FilterSql>, separator: String, empty: String): FilterSql =
    when (terms.size) {
        0 -> FilterSql(empty)
        1 -> terms.single()
        else -> FilterSql(
            sql = terms.joinToString(separator) { "(${it.sql})" },
            parameters = terms.flatMap { it.parameters },
        )
    }

internal val Sortable<*>.sqlSortDirection: String
    get() = if (ascending) "ASC" else "DESC"
