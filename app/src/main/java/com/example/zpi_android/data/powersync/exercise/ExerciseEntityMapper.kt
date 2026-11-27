package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.domain.exercise.Exercise
import kotlin.time.Instant

internal fun ExerciseEntity.toDomain(): Exercise = Exercise(
    id = id,
    name = nameSnapshot,
    description = description,
    templateId = templateId,
    result = ExerciseResultCodec.decode(result),
    countedSets = countedSets,
    status = Exercise.Status.valueOf(status),
    createdAt = Instant.fromEpochMilliseconds(createdAt),
    updatedAt = Instant.fromEpochMilliseconds(updatedAt),
    startedAt = Instant.fromEpochMilliseconds(startedAt),
    endedAt = endedAt?.let(Instant::fromEpochMilliseconds),
)
