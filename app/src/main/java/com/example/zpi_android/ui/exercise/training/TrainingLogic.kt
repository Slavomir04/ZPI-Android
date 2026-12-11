package com.example.zpi_android.ui.exercise.training

import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.session.Repetition
import kotlin.time.Instant

fun newTrainingExercise(template: ExerciseTemplate, plan: TrainingPlan, startedAtMs: Long): Exercise {
    val startedAt = Instant.fromEpochMilliseconds(startedAtMs)
    return Exercise(
        name = template.name,
        description = template.description,
        templateId = template.id,
        result = ExerciseResult(
            template = TemplateSnapshot(template.id, template.name, plan.settings, plan.sets),
            startedAtEpochMs = startedAtMs,
        ),
        status = Exercise.Status.IN_PROGRESS,
        createdAt = startedAt,
        startedAt = startedAt,
    )
}

fun Exercise.withRecordedSet(set: SetRecord, nowMs: Long): Exercise {
    val result = checkNotNull(result) { "Training exercise has no result" }
    return copy(
        result = result.copy(sets = result.sets.filterNot { it.setNumber == set.setNumber } + set),
        updatedAt = laterOf(updatedAt, nowMs),
    )
}

fun Exercise.finished(nowMs: Long): Exercise {
    val endedAt = laterOf(startedAt, nowMs)
    return copy(
        status = Exercise.Status.FINISHED,
        result = result?.copy(finishedAtEpochMs = endedAt.toEpochMilliseconds()),
        endedAt = endedAt,
        updatedAt = laterOf(updatedAt, nowMs),
    )
}

/** Mean of the repetitions' mean upward velocities, when at least one was measured. */
fun List<Repetition>.meanConcentricVelocity(): Double? =
    mapNotNull { it.meanConcentricVelocityMetersPerSecond }.takeIf { it.isNotEmpty() }?.average()

private fun laterOf(instant: Instant, epochMs: Long): Instant =
    maxOf(instant, Instant.fromEpochMilliseconds(epochMs))
