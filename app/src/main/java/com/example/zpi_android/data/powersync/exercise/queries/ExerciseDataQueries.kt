package com.example.zpi_android.data.powersync.exercise.queries

import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.entity.DataEntity.Companion.toDataEntity
import com.powersync.db.internal.ConnectionContext

internal object ExerciseDataQueries {
    fun findByExerciseId(context: ConnectionContext, exerciseId: String): DataEntity? = context.getOptional(
        "SELECT * FROM ${DataEntity.tableName} WHERE exercise_id = ?",
        listOf(exerciseId),
    ) { it.toDataEntity() }

    fun insert(context: ConnectionContext, entity: DataEntity) {
        context.execute(
            """
                INSERT INTO ${DataEntity.tableName}
                    (id, exercise_id, imu_samples, chart_settings, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            listOf(
                entity.id, entity.exerciseId, entity.imuSamples, entity.chartSettings,
                entity.createdAt, entity.updatedAt,
            ),
        )
    }

    fun update(context: ConnectionContext, entity: DataEntity) {
        context.execute(
            """
                UPDATE ${DataEntity.tableName}
                SET imu_samples = ?, chart_settings = ?, created_at = ?, updated_at = ?
                WHERE id = ?
            """.trimIndent(),
            listOf(entity.imuSamples, entity.chartSettings, entity.createdAt, entity.updatedAt, entity.id),
        )
    }

    fun deleteByExerciseId(context: ConnectionContext, exerciseId: String) {
        context.execute("DELETE FROM ${DataEntity.tableName} WHERE exercise_id = ?", listOf(exerciseId))
    }
}
