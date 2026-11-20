package com.example.zpi_android.data.powersync.exercise.queries

import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.entity.DataEntity.Companion.toDataEntity
import com.example.zpi_android.data.powersync.entity.ExerciseEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateEntity
import com.powersync.db.Queries
import com.powersync.db.internal.ConnectionContext

internal object ExerciseDataQueries {
    private const val ID_BATCH_SIZE = 900

    suspend fun findAccessibleById(queries: Queries, id: String, userId: String): DataEntity? = queries.getOptional(
        "$SELECT_ACCESSIBLE AND data.id = ?",
        listOf(userId, id),
    ) { it.toDataEntity() }

    suspend fun findAccessibleByExerciseIds(queries: Queries, exerciseIds: List<String>, userId: String): List<DataEntity> =
        exerciseIds.distinct().chunked(ID_BATCH_SIZE).flatMap { batch ->
            val data = queries.getAll(
                "$SELECT_ACCESSIBLE AND exercise.id IN (${batch.joinToString { "?" }})",
                listOf(userId) + batch,
                mapper = { it.toDataEntity() },
            ).associateBy { it.exerciseId }
            batch.mapNotNull(data::get)
        }

    fun findById(context: ConnectionContext, id: String): DataEntity? = context.getOptional(
        """
            SELECT id, exercise_id, imu_samples, chart_settings, created_at, updated_at
            FROM ${DataEntity.tableName} WHERE id = ?
        """.trimIndent(),
        listOf(id),
    ) { it.toDataEntity() }

    fun findByExerciseId(context: ConnectionContext, exerciseId: String): DataEntity? = context.getOptional(
        """
            SELECT id, exercise_id, imu_samples, chart_settings, created_at, updated_at
            FROM ${DataEntity.tableName} WHERE exercise_id = ?
        """.trimIndent(),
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

    private val SELECT_ACCESSIBLE = """
        SELECT data.id, data.exercise_id, data.imu_samples, data.chart_settings,
            data.created_at, data.updated_at
        FROM ${DataEntity.tableName} AS data
        INNER JOIN ${ExerciseEntity.tableName} AS exercise ON exercise.id = data.exercise_id
        INNER JOIN ${ExerciseTemplateEntity.tableName} AS template ON template.id = exercise.template_id
        WHERE exercise.user_id = ? AND template.user_id = exercise.user_id
            AND exercise.deleted_at IS NULL AND template.deleted_at IS NULL
    """.trimIndent()
}
