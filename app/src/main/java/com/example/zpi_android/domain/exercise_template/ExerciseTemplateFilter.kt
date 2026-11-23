package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.common.FilterCondition
import com.example.zpi_android.domain.common.FilterExpression
import com.example.zpi_android.domain.common.FilterExpression.And
import com.example.zpi_android.domain.common.SearchFilter
import com.example.zpi_android.domain.common.Sortable
import kotlin.time.Instant

data class ExerciseTemplateFilter(
    override val where: FilterExpression<Condition> = And(emptyList()),
    override val sort: Sortable<Column> = Sortable(Column.UPDATED_AT, ascending = true),
) : SearchFilter<ExerciseTemplateFilter.Condition, ExerciseTemplateFilter.Column> {
    sealed interface Condition : FilterCondition<Condition> {
        override val definition: Condition get() = this
    }

    /** Matches a name using a LIKE pattern, with % and _ as wildcards. */
    data class NameLike(val pattern: String) : Condition
    data class SupportsAppVersion(val version: Int) : Condition

    /**
     * [ids] is the full set of available device IDs. A template matches when its active
     * required device IDs form any subset of [ids], including the empty set and [ids] itself.
     */
    data class RequiredDevicesAvailable(val ids: Set<String>) : Condition

    /**
     * Matches the creation timestamp from [from] (inclusive) to [before] (exclusive).
     * A single null bound leaves that side open. Two null bounds match only a missing creation timestamp.
     */
    data class CreatedAt(val from: Instant? = null, val before: Instant? = null) : Condition {
        init {
            validateDates(from, before)
        }
    }

    /**
     * Matches the last update timestamp from [from] (inclusive) to [before] (exclusive).
     * A single null bound leaves that side open. Two null bounds match only a missing update timestamp.
     */
    data class UpdatedAt(val from: Instant? = null, val before: Instant? = null) : Condition {
        init {
            validateDates(from, before)
        }
    }

    enum class Column {
        NAME,
        UPDATED_AT,
        CREATED_AT
    }
}
