package com.example.zpi_android.domain.exercise

data class TrainingPlan(
    val sets: List<SetStep>,
    val settings: TrackingSettingsStep = TrackingSettingsStep(),
    val otherSteps: List<ExerciseStep> = emptyList(),
) {
    fun toSequence(): List<ExerciseStep> = listOf(settings) + sets + otherSteps
}

fun ExerciseTemplate.trainingPlan(): TrainingPlan = TrainingPlan(
    sets = sequenceJson.filterIsInstance<SetStep>().ifEmpty { listOf(SetStep()) },
    settings = sequenceJson.filterIsInstance<TrackingSettingsStep>().firstOrNull() ?: TrackingSettingsStep(),
    otherSteps = sequenceJson.filterNot { it is SetStep || it is TrackingSettingsStep },
)

fun ExerciseTemplate.withTrainingPlan(plan: TrainingPlan): ExerciseTemplate =
    copy(sequenceJson = plan.toSequence())
