package com.example.zpi_android.data.powersync.template

import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import kotlin.time.Instant

internal fun ExerciseTemplateEntity.toDomain(requiredDevices: List<Device> = emptyList()): ExerciseTemplate =
    ExerciseTemplate(
        id = id,
        userId = userId,
        name = name,
        description = description,
        minAppVersion = minAppVersion,
        sequenceJson = ExerciseTemplateCodec.decode(sequenceJson),
        requiredDevices = requiredDevices,
        createdAt = Instant.fromEpochMilliseconds(createdAt),
        updatedAt = Instant.fromEpochMilliseconds(updatedAt),
        deletedAt = deletedAt?.let(Instant::fromEpochMilliseconds),
    )
