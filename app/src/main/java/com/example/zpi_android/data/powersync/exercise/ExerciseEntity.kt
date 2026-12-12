package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.data.powersync.entity.EntityColumn
import com.example.zpi_android.data.powersync.entity.EntityColumns
import com.example.zpi_android.data.powersync.entity.PowerSyncEntityDefinition
import com.powersync.db.SqlCursor
import com.powersync.db.getLong
import com.powersync.db.getLongOptional
import com.powersync.db.getString
import com.powersync.db.getStringOptional

data class ExerciseEntity(
    val id: String,
    val userId: String,
    val templateId: String,
    val nameSnapshot: String,
    val description: String?,
    val result: String?,
    val countedSets: Int,
    val startedAt: Long,
    val endedAt: Long?,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object : PowerSyncEntityDefinition {
        override val tableName: String = "EXERCISE"

        override val columns: List<EntityColumn> = listOf(
            EntityColumns.text("user_id"),
            EntityColumns.text("template_id"),
            EntityColumns.text("name_snapshot"),
            EntityColumns.text("description"),
            EntityColumns.json("result"),
            EntityColumns.integer("counted_sets"),
            EntityColumns.integer("started_at"),
            EntityColumns.integer("ended_at"),
            EntityColumns.text("status"),
            EntityColumns.integer("created_at"),
            EntityColumns.integer("updated_at"),
        )

        override val uploadEnabled: Boolean = true

        @JvmStatic
        fun SqlCursor.toExerciseEntity(): ExerciseEntity = ExerciseEntity(
            id = getString("id"),
            userId = getString("user_id"),
            templateId = getString("template_id"),
            nameSnapshot = getString("name_snapshot"),
            description = getStringOptional("description"),
            result = getStringOptional("result"),
            countedSets = getLong("counted_sets").toInt(),
            startedAt = getLong("started_at"),
            endedAt = getLongOptional("ended_at"),
            status = getString("status"),
            createdAt = getLong("created_at"),
            updatedAt = getLong("updated_at"),
        )
    }
}
