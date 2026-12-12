package com.example.zpi_android.data.powersync.template

import com.example.zpi_android.data.powersync.entity.EntityColumn
import com.example.zpi_android.data.powersync.entity.EntityColumns
import com.example.zpi_android.data.powersync.entity.PowerSyncEntityDefinition
import com.powersync.db.SqlCursor
import com.powersync.db.getString

data class ExerciseTemplateDeviceEntity(
    val id: String,
    val idExerciseTemplate: String,
    val idDevice: String,
) {
    companion object : PowerSyncEntityDefinition {
        override val tableName: String = "EXERCISE_TEMPLATE_DEVICE"

        override val columns: List<EntityColumn> = listOf(
            EntityColumns.text("id_exercise_template"),
            EntityColumns.text("id_device"),
        )

        override val uploadEnabled: Boolean = true

        @JvmStatic
        fun SqlCursor.toExerciseTemplateDeviceEntity(): ExerciseTemplateDeviceEntity = ExerciseTemplateDeviceEntity(
            id = getString("id"),
            idExerciseTemplate = getString("id_exercise_template"),
            idDevice = getString("id_device"),
        )
    }
}
