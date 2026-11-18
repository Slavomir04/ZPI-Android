package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.data.powersync.device.toDomain
import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.entity.DeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateEntity
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.ExerciseHistoryItem
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.powersync.db.SqlCursor
import com.powersync.db.getLong
import com.powersync.db.getString
import com.powersync.db.getStringOptional
import kotlin.time.Instant

private val dataCodec = PowerSyncDataCodec()

internal fun ExerciseTemplateEntity.toDomain(requiredDevices: List<Device> = emptyList()): ExerciseTemplate =
    ExerciseTemplate(
        id = id,
        userId = userId,
        name = name,
        description = description,
        minAppVersion = minAppVersion,
        sequenceJson = dataCodec.jsonToExerciseSteps(sequenceJson),
        requiredDevices = requiredDevices,
        createdAt = Instant.fromEpochMilliseconds(createdAt),
        updatedAt = Instant.fromEpochMilliseconds(updatedAt),
        deletedAt = deletedAt?.let(Instant::fromEpochMilliseconds),
    )

internal fun DataEntity.toDomain(): ExerciseData = ExerciseData(
    imuSamples = dataCodec.jsonToImuSamples(imuSamples),
    chartSettings = dataCodec.jsonToChartSettings(chartSettings),
    createdAt = Instant.fromEpochMilliseconds(createdAt),
    updatedAt = Instant.fromEpochMilliseconds(updatedAt),
)

internal fun ExerciseEntity.toDomain(template: ExerciseTemplate, data: ExerciseData?): Exercise = Exercise(
    id = id,
    name = nameSnapshot,
    description = description,
    exerciseTemplate = template,
    result = dataCodec.jsonToExerciseResult(result),
    data = data,
    status = Exercise.Status.valueOf(status),
    createdAt = Instant.fromEpochMilliseconds(createdAt),
    updatedAt = Instant.fromEpochMilliseconds(updatedAt),
)

internal fun SqlCursor.toExerciseHistoryItem(): ExerciseHistoryItem = ExerciseHistoryItem(
    id = getString("id"),
    name = getString("name_snapshot"),
    templateId = getString("template_id"),
    startedAt = Instant.fromEpochMilliseconds(getLong("started_at")),
    status = Exercise.Status.valueOf(getString("status")),
    result = dataCodec.jsonToExerciseResult(getStringOptional("result")),
)

internal fun SqlCursor.joinedDevice(): Device? = getStringOptional("device_id")?.let { deviceId ->
    DeviceEntity(
        id = deviceId,
        name = getString("device_name"),
        firmwareVersion = getString("device_firmware_version"),
        deletedAt = null,
    ).toDomain()
}
