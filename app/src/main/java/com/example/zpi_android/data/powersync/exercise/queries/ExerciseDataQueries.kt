package com.example.zpi_android.data.powersync.exercise.queries

import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.entity.DataEntity.Companion.toDataEntity
import com.example.zpi_android.data.powersync.entity.ExerciseEntity
import com.powersync.db.Queries
import com.powersync.db.getStringOptional
import com.powersync.db.internal.ConnectionContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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
                entity.id, entity.exerciseId, entity.chartData, entity.chartSettings,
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
            listOf(entity.chartData, entity.chartSettings, entity.createdAt, entity.updatedAt, entity.id),
        )
    }

    /**
     * Sama kolumna wykresów (`imu_samples`) ćwiczenia [exerciseId] użytkownika [userId] – bez reszty ćwiczenia,
     * szablonu i urządzeń. Emituje `null`, gdy ćwiczenie nie ma DATA.
     *
     * `watch` PowerSync wymaga niepustego typu wiersza, więc pustą kolumnę mapujemy na `""`
     * (kodek czyta ją jako brak wykresów), a `null` zostaje tylko dla braku wiersza.
     */
    fun observeChartData(queries: Queries, exerciseId: String, userId: String): Flow<String?> = queries.watch<String>(
        """
            SELECT data.imu_samples AS chart_data
            FROM ${DataEntity.tableName} AS data
            INNER JOIN ${ExerciseEntity.tableName} AS exercise ON exercise.id = data.exercise_id
            WHERE data.exercise_id = ? AND exercise.user_id = ? AND exercise.deleted_at IS NULL
        """.trimIndent(),
        listOf(exerciseId, userId),
        mapper = { cursor -> cursor.getStringOptional("chart_data").orEmpty() },
    ).map { rows: List<String> -> rows.firstOrNull() }

    fun deleteByExerciseId(context: ConnectionContext, exerciseId: String) {
        context.execute("DELETE FROM ${DataEntity.tableName} WHERE exercise_id = ?", listOf(exerciseId))
    }
}
