package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.common.FilterCondition
import com.example.zpi_android.domain.common.FilterExpression
import com.example.zpi_android.domain.common.FilterExpression.And
import com.example.zpi_android.domain.common.SearchFilter
import com.example.zpi_android.domain.common.Sortable
import kotlin.time.Instant

data class ExerciseFilter(
    override val where: FilterExpression<Condition> = And(emptyList()),
    override val sort: Sortable<Column> = Sortable(Column.STARTED_AT, ascending = false),
) : SearchFilter<ExerciseFilter.Condition, ExerciseFilter.Column> {
    sealed interface Condition : FilterCondition<Condition> {
        override val definition: Condition get() = this
    }

    /** Matches a normalized name using a LIKE pattern, with % and _ as wildcards. */
    data class NameLike(val pattern: String) : Condition
    data class Status(val status: Exercise.Status) : Condition
    data class TemplateIs(val id: String) : Condition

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
     * Matches the start timestamp from [from] (inclusive) to [before] (exclusive).
     * A single null bound leaves that side open. Two null bounds match only a missing start timestamp.
     */
    data class StartedAt(val from: Instant? = null, val before: Instant? = null) : Condition {
        init {
            validateDates(from, before)
        }
    }

    /**
     * Matches the end timestamp from [from] (inclusive) to [before] (exclusive).
     * A single null bound leaves that side open. Two null bounds match only a missing end timestamp.
     */
    data class EndedAt(val from: Instant? = null, val before: Instant? = null) : Condition {
        init {
            validateDates(from, before)
        }
    }

    /** Both set-count bounds are inclusive. */
    data class CountedSets(val min: Int? = null, val max: Int? = null) : Condition {
        init {
            require(min == null || min >= 0) { "Minimum set count must not be negative" }
            require(max == null || max >= 0) { "Maximum set count must not be negative" }
            require(min == null || max == null || min <= max) {
                "Minimum set count must not exceed maximum set count"
            }
        }
    }

    enum class Column {
        NAME,
        STATUS,
        TEMPLATE_ID,
        CREATED_AT,
        UPDATED_AT,
        STARTED_AT,
        ENDED_AT,
        COUNTED_SETS
    }
}

internal fun validateDates(from: Instant?, before: Instant?) {
    require(from == null || before == null || from <= before) {
        "The lower date bound must not be after the upper bound"
    }
}
