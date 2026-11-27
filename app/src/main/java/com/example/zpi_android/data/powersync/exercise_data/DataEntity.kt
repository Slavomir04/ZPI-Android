package com.example.zpi_android.data.powersync.exercise_data

import com.example.zpi_android.data.powersync.entity.EntityColumn
import com.example.zpi_android.data.powersync.entity.EntityColumns
import com.example.zpi_android.data.powersync.entity.PowerSyncEntityDefinition
import com.powersync.db.SqlCursor
import com.powersync.db.getLong
import com.powersync.db.getString
import com.powersync.db.getStringOptional

data class DataEntity(
    val id: String,
    val exerciseId: String,
    val charts: String?,
    val chartSettings: String?,
    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object : PowerSyncEntityDefinition {
        override val tableName: String = "DATA"

        override val columns: List<EntityColumn> = listOf(
            EntityColumns.text("exercise_id"),
            EntityColumns.json("charts"),
            EntityColumns.json("chart_settings"),
            EntityColumns.integer("created_at"),
            EntityColumns.integer("updated_at"),
        )

        override val uploadEnabled: Boolean = true

        @JvmStatic
        fun SqlCursor.toDataEntity(): DataEntity = DataEntity(
            id = getString("id"),
            exerciseId = getString("exercise_id"),
            charts = getStringOptional("charts"),
            chartSettings = getStringOptional("chart_settings"),
            createdAt = getLong("created_at"),
            updatedAt = getLong("updated_at"),
        )
    }

}
