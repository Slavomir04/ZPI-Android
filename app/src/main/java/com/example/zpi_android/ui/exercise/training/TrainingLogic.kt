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

enum class MovementDirection { UP, DOWN, STILL }

/** Below this speed the barbell is shown as standing, so sensor noise does not flip the arrow. */
const val STILL_SPEED_METERS_PER_SECOND = 0.05

fun directionOf(velocityMetersPerSecond: Double): MovementDirection = when {
    velocityMetersPerSecond > STILL_SPEED_METERS_PER_SECOND -> MovementDirection.UP
    velocityMetersPerSecond < -STILL_SPEED_METERS_PER_SECOND -> MovementDirection.DOWN
    else -> MovementDirection.STILL
}

fun SetRecord.withCorrection(reps: Int?, weightKg: Double?): SetRecord =
    copy(correctedReps = reps, correctedWeightKg = weightKg)

/** Mean of the repetitions' mean upward velocities, when at least one was measured. */
fun List<Repetition>.meanConcentricVelocity(): Double? =
    mapNotNull { it.meanConcentricVelocityMetersPerSecond }.takeIf { it.isNotEmpty() }?.average()

/** Mean of the repetitions' mean lowering speeds, when at least one was measured. */
fun List<Repetition>.meanEccentricVelocity(): Double? =
    mapNotNull { it.meanEccentricVelocityMetersPerSecond }.takeIf { it.isNotEmpty() }?.average()

private fun laterOf(instant: Instant, epochMs: Long): Instant =
    maxOf(instant, Instant.fromEpochMilliseconds(epochMs))
