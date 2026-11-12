package com.example.zpi_android.data.powersync

import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.entity.DeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateDeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateEntity
import com.powersync.db.schema.Schema
val ZpiSchema = Schema(
    DataEntity.toTable(),
    DeviceEntity.toTable(),
    ExerciseEntity.toTable(),
    ExerciseTemplateEntity.toTable(),
    ExerciseTemplateDeviceEntity.toTable(),
)
