package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.common.FilterCondition
import com.example.zpi_android.domain.common.FilterExpression
import com.example.zpi_android.domain.common.FilterExpression.And
import com.example.zpi_android.domain.common.SearchFilter
import com.example.zpi_android.domain.common.SortOrder
import com.example.zpi_android.domain.common.Sortable

data class ExerciseTemplateFilter(
    override val where: FilterExpression<Condition> = And(emptyList()),
    override val sort: Sortable<Column> = SortOrder(Column.UPDATED_AT, ascending = true),
) : SearchFilter<ExerciseTemplateFilter.Condition, ExerciseTemplateFilter.Column> {
    sealed interface Condition : FilterCondition<Condition> {
        override val definition: Condition get() = this
    }

    /** Matches a name using a LIKE pattern, with % and _ as wildcards. */
    data class NameLike(val pattern: String) : Condition
    data class SupportsAppVersion(val version: Int) : Condition

    /** Every active device required by the template must be in ids. */
    data class RequiredDevicesAvailable(val ids: Set<String>) : Condition

    enum class Column {
        NAME,
        UPDATED_AT,
        CREATED_AT
    }
}
