package com.example.zpi_android.ui.exercise.training

import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.session.Repetition
import com.example.zpi_android.domain.exercise.session.RepetitionSymmetry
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

/** @param sides sides of the modules in this set; the exercise keeps the last ones used */
fun Exercise.withRecordedSet(set: SetRecord, nowMs: Long, sides: SideAssignment? = null): Exercise {
    val result = checkNotNull(result) { "Training exercise has no result" }
    return copy(
        result = result.copy(
            sets = result.sets.filterNot { it.setNumber == set.setNumber } + set,
            sideAssignment = sides ?: result.sideAssignment,
        ),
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

/** One module leads a set and a second connected one is its spare. */
const val MODULES_PER_SET = 2

/** Modules for the next set: those of the open session that are still connected first, then other connected ones. */
fun chooseModules(connected: List<String>, inSession: List<String>, required: Int): List<String> =
    (inSession.filter { it in connected } + connected.filterNot { it in inSession }).take(required)

/** End of the module address, e.g. "…3F:A1". */
fun shortDeviceId(deviceId: String): String {
    val parts = deviceId.split(':')
    return if (parts.size > 2) parts.takeLast(2).joinToString(":", prefix = "…") else deviceId
}

/** Symmetry of the last repetition that has one. */
fun List<Repetition>.lastSymmetry(): Repetition? = lastOrNull { it.symmetry != null }

/** At this tilt and more the bubble of the spirit level reaches the end. */
const val LEVEL_FULL_SCALE_DEGREES = 10.0

/** Bubble position from -1 (left end) to 1 (right end): as in a spirit level it moves towards the higher end. */
fun levelOffset(rightEndUpDegrees: Double?): Float =
    ((rightEndUpDegrees ?: 0.0) / LEVEL_FULL_SCALE_DEGREES).coerceIn(-1.0, 1.0).toFloat()

/** Marks of the spirit level at the tilts that end the ratings of [RepetitionSymmetry]. */
val LEVEL_MARKS: List<Float> = listOf(RepetitionSymmetry.LEVEL_MAX_DEGREES, RepetitionSymmetry.SLIGHT_MAX_DEGREES)
    .flatMap { listOf(-it, it) }
    .map { levelOffset(it) }

/** Mean of the repetitions' mean upward velocities, when at least one was measured. */
fun List<Repetition>.meanConcentricVelocity(): Double? =
    mapNotNull { it.meanConcentricVelocityMetersPerSecond }.takeIf { it.isNotEmpty() }?.average()

/** Mean of the repetitions' mean lowering speeds, when at least one was measured. */
fun List<Repetition>.meanEccentricVelocity(): Double? =
    mapNotNull { it.meanEccentricVelocityMetersPerSecond }.takeIf { it.isNotEmpty() }?.average()

private fun laterOf(instant: Instant, epochMs: Long): Instant =
    maxOf(instant, Instant.fromEpochMilliseconds(epochMs))
