package com.example.zpi_android.ui

import com.example.zpi_android.domain.exercise.*
import com.example.zpi_android.ui.exercise.TemplateListItem
import kotlin.time.Instant

object ScreenFixtures {
    const val time = 1_790_000_000_000L
    val settings = TrackingSettingsStep(movementDynamics = true, repCounting = true, pauseTracking = true, symmetryTracking = true)
    val template = ExerciseTemplate(id = "template", userId = "user", name = "Martwy ciąg",
        description = "Trening techniki", sequenceJson = listOf(settings, SetStep(5, 80.0), SetStep(5, 80.0)),
        createdAt = Instant.fromEpochMilliseconds(time))
    fun item(owned: Boolean = true) = TemplateListItem(template, template.trainingPlan(), owned)
    val result = ExerciseResult(
        template = TemplateSnapshot(template.id, template.name, settings, listOf(SetStep(5, 80.0), SetStep(5, 80.0))),
        startedAtEpochMs = time, finishedAtEpochMs = time + 120_000,
        sets = (1..2).map { number -> SetRecord(setNumber = number, plannedReps = 5, plannedWeightKg = 80.0,
            detectedReps = if (number == 1) 5 else 3, startedAtEpochMs = time + number * 30_000,
            durationMs = 20_000, pauses = listOf(PauseRecord(5_000, 6_000)), peakAccelerationMs2 = 4f,
            reps = (1..3).map { RepRecord(it, it * 3000L, it * 3000L + 2000, 4f,
                meanConcentricVelocityMetersPerSecond = 0.6, peakConcentricVelocityMetersPerSecond = 0.9,
                meanEccentricVelocityMetersPerSecond = 0.4, peakEccentricVelocityMetersPerSecond = 0.7) },
            symmetry = SymmetryRecord("test", true, listOf(RepSymmetryRecord(1, 90, BodySide.LEFT), RepSymmetryRecord(2, 95, BodySide.RIGHT)))) },
    )
    val exercise = Exercise(id = "exercise", name = "Trening testowy", templateId = template.id,
        status = Exercise.Status.FINISHED, createdAt = Instant.fromEpochMilliseconds(time), result = result)
}
