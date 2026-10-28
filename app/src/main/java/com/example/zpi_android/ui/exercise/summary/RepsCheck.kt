package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.TrackingSettingsStep

/*
 * Sprawdzanie powtórzeń po serii – czyste funkcje (bez Compose), testowane zwykłym JUnit.
 *
 * Zasada liczenia: do wyników trafia korekta, a bez niej wartość wykryta
 * ([SetRecord.effectiveReps]). Plan nigdy nie podmienia wyniku po cichu – gdy wykrycie różni się od planu,
 * aplikacja pyta, a wybór użytkownika zapisuje się jako zwykła korekta (correctedReps).
 */

/**
 * Wykrycie różni się od planu i użytkownik jeszcze nie wybrał, ile powtórzeń zrobił.
 *
 * @property plannedReps liczba powtórzeń z planu
 * @property detectedReps liczba powtórzeń wykryta przez analizę
 */
data class RepsMismatch(val plannedReps: Int, val detectedReps: Int)

/**
 * `null` = nie ma o co pytać: liczba zgodna z planem, użytkownik już wybrał/poprawił,
 * brak planu albo wykrycia, albo szablon nie liczy powtórzeń.
 */
fun SetRecord.repsMismatch(settings: TrackingSettingsStep): RepsMismatch? {
    if (!settings.repCounting || correctedReps != null) return null
    val planned = plannedReps ?: return null
    val detected = detectedReps ?: return null
    return if (planned != detected) RepsMismatch(planned, detected) else null
}

/** Podpis pod liczbą powtórzeń na kafelku – skąd wzięła się liczba. */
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
