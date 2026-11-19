package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.TrackingSettingsStep

// Plan nigdy nie podmienia wyniku po cichu: przy różnicy aplikacja pyta, a wybór zapisuje się jako correctedReps.
data class RepsMismatch(val plannedReps: Int, val detectedReps: Int)

fun SetRecord.repsMismatch(settings: TrackingSettingsStep): RepsMismatch? {
    if (!settings.repCounting || correctedReps != null) return null
    val planned = plannedReps ?: return null
    val detected = detectedReps ?: return null
    return if (planned != detected) RepsMismatch(planned, detected) else null
}

fun SetRecord.repsSourceNote(settings: TrackingSettingsStep): String {
    repsMismatch(settings)?.let { return "wykryte · plan: ${it.plannedReps} – sprawdź" }
    val corrected = correctedReps
    return when {
        corrected == null -> plannedReps?.let { "plan: $it" } ?: "wykryte automatycznie"
        corrected == detectedReps -> "potwierdzone" + (plannedReps?.let { " (plan: $it)" } ?: "")
        corrected == plannedReps -> "ustawione z planu (wykryto ${detectedReps ?: "—"})"
        else -> "poprawione ręcznie (wykryto ${detectedReps ?: "—"})"
    }
}
