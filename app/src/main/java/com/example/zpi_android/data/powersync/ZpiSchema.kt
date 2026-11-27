package com.example.zpi_android.data.powersync

import com.example.zpi_android.data.powersync.device.DeviceEntity
import com.example.zpi_android.data.powersync.exercise.ExerciseEntity
import com.example.zpi_android.data.powersync.exercise_data.DataEntity
import com.example.zpi_android.data.powersync.template.ExerciseTemplateDeviceEntity
import com.example.zpi_android.data.powersync.template.ExerciseTemplateEntity
import com.powersync.db.schema.Schema
val ZpiSchema = Schema(
    DataEntity.toTable(),
    DeviceEntity.toTable(),
    ExerciseEntity.toTable(),
    ExerciseTemplateEntity.toTable(),
    ExerciseTemplateDeviceEntity.toTable(),
)
