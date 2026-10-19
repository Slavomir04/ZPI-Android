
package com.example.zpi_android.data.powersync.entity

import com.powersync.db.schema.Column
import com.powersync.db.schema.Table

enum class ColumnEncoding {
    DEFAULT,
    JSON
}

data class EntityColumn(
    val column: Column,
    val name: String,
    val encoding: ColumnEncoding = ColumnEncoding.DEFAULT
)

object EntityColumns {

    fun text(name: String): EntityColumn = EntityColumn(
        column = Column.text(name),
        name = name
    )

    fun json(name: String): EntityColumn = EntityColumn(
        column = Column.text(name),
        name = name,
        encoding = ColumnEncoding.JSON
    )

    fun integer(name: String): EntityColumn = EntityColumn(
        column = Column.integer(name),
        name = name
    )
}

interface PowerSyncEntityDefinition {

    val tableName: String

    val columns: List<EntityColumn>

    val uploadEnabled: Boolean
        get() = false

    val jsonColumns: Set<String>
        get() = columns
            .filter { it.encoding == ColumnEncoding.JSON }
            .mapTo(mutableSetOf()) { it.name }

    fun toTable(): Table = Table(
        name = tableName,
        columns = columns.map { it.column }
    )

}
