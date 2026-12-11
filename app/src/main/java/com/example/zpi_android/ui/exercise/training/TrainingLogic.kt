package com.example.zpi_android.ui.exercise.training

import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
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

/** Modules for the next set: those of the open session that are still connected first, then other connected ones. */
fun chooseModules(connected: List<String>, inSession: List<String>, required: Int): List<String> =
    (inSession.filter { it in connected } + connected.filterNot { it in inSession }).take(required)

/**
 * Sides of two modules. The chosen sides stay while both modules are used; otherwise the module with the lower
 * address is on the left. Modules cannot identify themselves yet, so the user swaps the sides when they are wrong.
 */
fun sidesFor(modules: List<String>, chosen: SideAssignment?): SideAssignment? {
    if (modules.size != TrackingSettingsStep.SYMMETRY_DEVICE_COUNT) return null
    if (chosen != null && chosen.names(modules)) return chosen
    val (left, right) = modules.sorted()
    return SideAssignment(left, right, SideAssignment.Method.MANUAL)
}

/** True when the sides are assigned to exactly these modules. */
fun SideAssignment.names(deviceIds: List<String>): Boolean = setOf(leftDeviceId, rightDeviceId) == deviceIds.toSet()

/** End of the module address, e.g. "…3F:A1". */
fun shortDeviceId(deviceId: String): String {
    val parts = deviceId.split(':')
    return if (parts.size > 2) parts.takeLast(2).joinToString(":", prefix = "…") else deviceId
}

/** Symmetry of the last repetition that has one. */
fun List<Repetition>.lastSymmetry(): Repetition? = lastOrNull { it.symmetry != null }

/** At this symmetry and below the bubble of the spirit level reaches its end. */
const val LEVEL_FULL_SCALE_PERCENT = 70

/** Bubble position from -1 (left end) to 1 (right end): it moves to the side whose end of the barbell rose faster. */
fun levelOffset(symmetry: RepetitionSymmetry?): Float {
    if (symmetry == null) return 0f
    val direction = when (symmetry.dominantSide) {
        BodySide.LEFT -> -1f
        BodySide.RIGHT -> 1f
        null -> return 0f
    }
    return direction * ((100f - symmetry.percent) / (100 - LEVEL_FULL_SCALE_PERCENT)).coerceIn(0f, 1f)
}

fun symmetryText(symmetry: RepetitionSymmetry): String = "${symmetry.percent} % · " + when (symmetry.dominantSide) {
    BodySide.LEFT -> "przewaga lewej"
    BodySide.RIGHT -> "przewaga prawej"
    null -> "pełna symetria"
}

fun sideLabel(side: BodySide): String = when (side) {
    BodySide.LEFT -> "lewej strony"
    BodySide.RIGHT -> "prawej strony"
}

/** Mean of the repetitions' mean upward velocities, when at least one was measured. */
fun List<Repetition>.meanConcentricVelocity(): Double? =
    mapNotNull { it.meanConcentricVelocityMetersPerSecond }.takeIf { it.isNotEmpty() }?.average()

/** Mean of the repetitions' mean lowering speeds, when at least one was measured. */
fun List<Repetition>.meanEccentricVelocity(): Double? =
    mapNotNull { it.meanEccentricVelocityMetersPerSecond }.takeIf { it.isNotEmpty() }?.average()

private fun laterOf(instant: Instant, epochMs: Long): Instant =
    maxOf(instant, Instant.fromEpochMilliseconds(epochMs))
