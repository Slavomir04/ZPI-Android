package com.example.zpi_android.domain.common

sealed interface FilterExpression<out Definition> {
    /** All terms must match. An empty conjunction matches every item. */
    data class And<out Definition>(val terms: List<FilterExpression<Definition>>) : FilterExpression<Definition> {
        constructor(vararg terms: FilterExpression<Definition>) : this(terms.toList())
    }

    /** At least one term must match. An empty disjunction matches no items. */
    data class Or<out Definition>(val terms: List<FilterExpression<Definition>>) : FilterExpression<Definition> {
        constructor(vararg terms: FilterExpression<Definition>) : this(terms.toList())
    }

    data class Not<out Definition>(val term: FilterExpression<Definition>) : FilterExpression<Definition>
}

interface FilterCondition<out Definition> : FilterExpression<Definition> {
    val definition: Definition
}

operator fun <Definition> FilterExpression<Definition>.not(): FilterExpression<Definition> =
    FilterExpression.Not(this)
