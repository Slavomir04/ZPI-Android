package com.example.zpi_android.data.powersync.entity

import com.powersync.db.SqlCursor
import com.powersync.db.getLong
import com.powersync.db.getString
import com.powersync.db.getStringOptional

data class DataEntity(
    val id: String,
    val exerciseId: String,
    /**
     * JSON punktów wykresów ([com.example.zpi_android.domain.exercise.ExerciseCharts]). Kolumna nazywa się
     * historycznie `imu_samples` – dawniej trzymała surowe próbki; starsze wiersze mogą mieć tam jeszcze tablicę próbek.
     */
    val chartData: String,
    val chartSettings: String?,
    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object : PowerSyncEntityDefinition {
        override val tableName: String = "DATA"

        override val columns: List<EntityColumn> = listOf(
            EntityColumns.text("exercise_id"),
            EntityColumns.json("imu_samples"),
            EntityColumns.json("chart_settings"),
            EntityColumns.integer("created_at"),
            EntityColumns.integer("updated_at"),
        )

        override val uploadEnabled: Boolean = true

        @JvmStatic
        fun SqlCursor.toDataEntity(): DataEntity = DataEntity(
            id = getString("id"),
            exerciseId = getString("exercise_id"),
            chartData = getString("imu_samples"),
            chartSettings = getStringOptional("chart_settings"),
            createdAt = getLong("created_at"),
            updatedAt = getLong("updated_at"),
        )
    }

}
