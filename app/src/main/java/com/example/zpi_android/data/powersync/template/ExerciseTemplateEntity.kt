package com.example.zpi_android.data.powersync.template

import com.example.zpi_android.data.powersync.entity.EntityColumn
import com.example.zpi_android.data.powersync.entity.EntityColumns
import com.example.zpi_android.data.powersync.entity.PowerSyncEntityDefinition
import com.powersync.db.SqlCursor
import com.powersync.db.getLong
import com.powersync.db.getLongOptional
import com.powersync.db.getString
import com.powersync.db.getStringOptional

data class ExerciseTemplateEntity(
    val id: String,
    val userId: String?,
    val name: String,
    val description: String?,
    val minAppVersion: Int?,
    val sequenceJson: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
) {
    companion object : PowerSyncEntityDefinition {
        override val tableName: String = "EXERCISE_TEMPLATE"

        override val columns: List<EntityColumn> = listOf(
            EntityColumns.text("user_id"),
            EntityColumns.text("name"),
            EntityColumns.text("description"),
            EntityColumns.integer("min_app_version"),
            EntityColumns.json("sequence_json"),
            EntityColumns.integer("created_at"),
            EntityColumns.integer("updated_at"),
            EntityColumns.integer("deleted_at"),
        )

        override val uploadEnabled: Boolean = true

        @JvmStatic
        fun SqlCursor.toExerciseTemplateEntity(): ExerciseTemplateEntity = ExerciseTemplateEntity(
            id = getString("id"),
            userId = getStringOptional("user_id"),
            name = getString("name"),
            description = getStringOptional("description"),
            minAppVersion = getLongOptional("min_app_version")?.toInt(),
            sequenceJson = getString("sequence_json"),
            createdAt = getLong("created_at"),
            updatedAt = getLong("updated_at"),
            deletedAt = getLongOptional("deleted_at"),
        )
    }
}
