package com.example.zpi_android.domain.device

import com.example.zpi_android.domain.common.FilterCondition
import com.example.zpi_android.domain.common.FilterExpression
import com.example.zpi_android.domain.common.FilterExpression.And
import com.example.zpi_android.domain.common.SearchFilter
import com.example.zpi_android.domain.common.SortOrder
import com.example.zpi_android.domain.common.Sortable

data class DeviceFilter(
    override val where: FilterExpression<Condition> = And(emptyList()),
    override val sort: Sortable<Column> = SortOrder(Column.NAME, ascending = true),
) : SearchFilter<DeviceFilter.Condition, DeviceFilter.Column> {
    sealed interface Condition : FilterCondition<Condition> {
        override val definition: Condition get() = this
    }

    /** Matches a name using a LIKE pattern, with % and _ as wildcards. */
    data class NameLike(val pattern: String) : Condition
    data class FirmwareVersionIs(val version: String) : Condition

    enum class Column {
        NAME,
        FIRMWARE_VERSION
    }
}
