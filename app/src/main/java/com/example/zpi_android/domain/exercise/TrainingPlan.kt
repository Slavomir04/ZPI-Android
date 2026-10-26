package com.example.zpi_android.domain.exercise

/**
 * Wygodny widok na plan treningu zapisany w [ExerciseTemplate.sequenceJson].
 *
 * Ekrany pracują na tym obiekcie, a nie bezpośrednio na liście kroków. Dzięki temu decyzja
 * „jak przechowujemy serie i ustawienia pomiaru” jest zamknięta w tym jednym pliku –
 * gdyby zespół wolał osobną kolumnę w bazie, zmienia się tylko [trainingPlan] i [withTrainingPlan].
 */
data class TrainingPlan(
    val sets: List<SetStep>,
    val settings: TrackingSettingsStep = TrackingSettingsStep(),
    /** Pozostałe kroki (np. Movement / Stop) – nie są edytowane w UI, ale są zachowywane przy zapisie. */
    val otherSteps: List<ExerciseStep> = emptyList(),
) {
    /** Kolejność w sekwencji: ustawienia, serie, potem pozostałe kroki. */
    fun toSequence(): List<ExerciseStep> = listOf(settings) + sets + otherSteps
}

/** Odczytuje plan z sekwencji szablonu. Szablon bez serii (np. starszy) dostaje jedną serię bez założeń. */
fun ExerciseTemplate.trainingPlan(): TrainingPlan = TrainingPlan(
    sets = sequenceJson.filterIsInstance<SetStep>().ifEmpty { listOf(SetStep()) },
    settings = sequenceJson.filterIsInstance<TrackingSettingsStep>().firstOrNull() ?: TrackingSettingsStep(),
    otherSteps = sequenceJson.filterNot { it is SetStep || it is TrackingSettingsStep },
)

/** Zwraca kopię szablonu z podmienioną sekwencją. */
fun ExerciseTemplate.withTrainingPlan(plan: TrainingPlan): ExerciseTemplate =
    copy(sequenceJson = plan.toSequence())
