package com.example.zpi_android.data.powersync

import com.example.zpi_android.domain.common.FilterCondition
import com.example.zpi_android.domain.common.FilterExpression
import kotlin.time.Instant

internal fun <Condition> FilterExpression<Condition>.toSql(renderCondition: (Condition) -> String): String =
    when (this) {
        is FilterExpression.And -> if (terms.isEmpty()) "1" else {
            terms.joinToString(" AND ", "(", ")") { it.toSql(renderCondition) }
        }
        is FilterExpression.Or -> if (terms.isEmpty()) "0" else {
            terms.joinToString(" OR ", "(", ")") { it.toSql(renderCondition) }
        }
        // A condition that evaluates to NULL does not match, so its negation does.
        is FilterExpression.Not -> "NOT COALESCE(${term.toSql(renderCondition)}, 0)"
        is FilterCondition -> "(${renderCondition(definition)})"
    }

internal fun dateRangeSql(
    column: String,
    from: Instant?,
    before: Instant?,
    parameters: MutableList<Any?>,
): String {
    if (from == null && before == null) return "$column IS NULL"
    return rangeSql(column, from?.toEpochMilliseconds(), before?.toEpochMilliseconds(), "<", parameters)
}

internal fun rangeSql(
    column: String,
    lower: Number?,
    upper: Number?,
    upperOperator: String,
    parameters: MutableList<Any?>,
): String {
    val bounds = buildList {
        if (lower != null) {
            parameters += lower
            add("$column >= ?")
        }
        if (upper != null) {
            parameters += upper
            add("$column $upperOperator ?")
        }
    }
    return bounds.joinToString(" AND ").ifEmpty { "1" }
}
