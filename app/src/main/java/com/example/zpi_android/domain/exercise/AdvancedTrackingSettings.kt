package com.example.zpi_android.domain.exercise

import kotlinx.serialization.Serializable

/**
 * Zaawansowane parametry analizy ruchu w szablonie.
 *
 * Od przejścia na silnik faz Sławka nie ma ich w edytorze: powtórzenia i pauzy wynikają z faz ruchu.
 * Zapisane wartości dalej stroją tracker prędkości ([com.example.zpi_android.domain.module.velocityTrackerSettings]).
 *
 * Zapisywane w [TrackingSettingsStep.advanced] (JSON sekwencji szablonu, bez zmian w bazie).
 * `null` w szablonie = wartości domyślne, więc istniejące szablony działają bez migracji.
 * Pola mają wartości domyślne równe dotychczasowym ustawieniom modułów – szablon bez zmian liczy dokładnie tak jak wcześniej.
 *
 * To prototyp do strojenia na prawdziwych nagraniach – zakresy i nazwy mogą się jeszcze zmienić.
 */
@Serializable
data class AdvancedTrackingSettings(
    /**
     * Tolerancja bezruchu (m/s², wygładzone przyspieszenie ruchu): poniżej – sztanga „stoi”.
     * Ustawia wykrywanie pauz wprost, a próg bezruchu trackera prędkości proporcjonalnie (patrz moduły).
     * Większa wartość = drżenie rąk w pauzie nadal liczy się jako bezruch.
     */
    val stillnessToleranceMs2: Float = 0.6f,
    /** Tolerancja obrotu w bezruchu (°/s) – tracker prędkości. */
    val stillnessRotationDps: Float = 4f,
    /** Ile musi trwać bezruch, żeby wyzerować prędkość (s). */
    val stillnessMinSeconds: Float = 0.2f,
    /** Próg startu ruchu (m/s²): po jego przekroczeniu licznik uznaje, że zaczęło się powtórzenie. */
    val repStartThresholdMs2: Float = 2.0f,
    /** Minimalny czas powtórzenia (s) – krótsze „zrywy” (poprawianie chwytu, drgania) są pomijane. */
    val repMinDurationSeconds: Float = 0.4f,
    /** Ile musi trwać spokój, żeby zakończyć powtórzenie (s). */
    val repEndRestSeconds: Float = 0.25f,
    /** Limit niepewności prędkości (m/s): po długim ruchu bez zatrzymania pomiar przechodzi w „niepewny”. */
    val velocityUncertaintyLimitMs: Float = 1.0f,
) {
    /** Czy wszystkie wartości są domyślne. */
    val isDefault: Boolean get() = this == AdvancedTrackingSettings()

    /** Liczba parametrów zmienionych względem domyślnych. */
    val changedCount: Int
        get() {
            val defaults = AdvancedTrackingSettings()
            return listOf(
                stillnessToleranceMs2 != defaults.stillnessToleranceMs2,
                stillnessRotationDps != defaults.stillnessRotationDps,
                stillnessMinSeconds != defaults.stillnessMinSeconds,
                repStartThresholdMs2 != defaults.repStartThresholdMs2,
                repMinDurationSeconds != defaults.repMinDurationSeconds,
                repEndRestSeconds != defaults.repEndRestSeconds,
                velocityUncertaintyLimitMs != defaults.velocityUncertaintyLimitMs,
            ).count { it }
        }

    /** Wartości przycięte do dozwolonych zakresów (np. po wczytaniu szablonu z innej wersji aplikacji). */
    fun coerced(): AdvancedTrackingSettings {
        val tolerance = stillnessToleranceMs2.coerceIn(STILLNESS_TOLERANCE_RANGE)
        return copy(
            stillnessToleranceMs2 = tolerance,
            stillnessRotationDps = stillnessRotationDps.coerceIn(STILLNESS_ROTATION_RANGE),
            stillnessMinSeconds = stillnessMinSeconds.coerceIn(STILLNESS_MIN_SECONDS_RANGE),
            // Histereza: start ruchu wyraźnie nad bezruchem (przycięta tolerancja, więc wynik zawsze mieści się w zakresie).
            repStartThresholdMs2 = repStartThresholdMs2.coerceIn(REP_START_RANGE).coerceAtLeast(tolerance + MIN_THRESHOLD_GAP),
            repMinDurationSeconds = repMinDurationSeconds.coerceIn(REP_MIN_DURATION_RANGE),
            repEndRestSeconds = repEndRestSeconds.coerceIn(REP_END_REST_RANGE),
            velocityUncertaintyLimitMs = velocityUncertaintyLimitMs.coerceIn(VELOCITY_LIMIT_RANGE),
        )
    }

    /** Dozwolone zakresy (wspólne dla suwaków i walidacji). */
    companion object {
        val STILLNESS_TOLERANCE_RANGE = 0.1f..1.5f
        val STILLNESS_ROTATION_RANGE = 1f..15f
        val STILLNESS_MIN_SECONDS_RANGE = 0.05f..0.6f
        val REP_START_RANGE = 0.5f..6f
        val REP_MIN_DURATION_RANGE = 0.1f..1.5f
        val REP_END_REST_RANGE = 0.1f..1.0f
        val VELOCITY_LIMIT_RANGE = 0.3f..3f
        /** Próg startu ruchu musi być wyraźnie wyżej niż tolerancja bezruchu (histereza). */
        const val MIN_THRESHOLD_GAP = 0.3f
    }
}
