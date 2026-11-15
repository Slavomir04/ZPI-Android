package com.example.zpi_android.domain.exercise

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Kroki opisujące plan treningu w szablonie – implementacje `sealed interface ExerciseStep` (obok Stop i Movement),
 * zapisywane w tej samej kolumnie `sequence_json` w EXERCISE_TEMPLATE, bez osobnych tabel.
 * kotlinx.serialization zbiera podklasy z osobnego pliku, o ile są w tym samym pakiecie i module.
 */

/** Jedna seria: planowana liczba powtórzeń i ciężar. `null` = nie określono (np. ćwiczenie z masą ciała). */
@Serializable
@SerialName("Set")
data class SetStep(
    /** Planowana liczba powtórzeń. */
    val reps: Int? = null,
    /** Planowany ciężar (kg). */
    val weightKg: Double? = null,
) : ExerciseStep

/**
 * Które parametry ruchu są mierzone i pokazywane na żywo w trakcie serii.
 * Występuje raz w sekwencji szablonu (na początku).
 *
 * Pola opisują **decyzję użytkownika o widoczności** statystyk. To, co faktycznie trzeba policzyć,
 * wynika z zależności między metrykami – patrz [requiredAnalyses].
 */
@Serializable
@SerialName("TrackingSettings")
data class TrackingSettingsStep(
    /** Czy mierzyć dynamikę ruchu: prędkość pionową (m/s) i przyspieszenie (m/s²). */
    val movementDynamics: Boolean = true,
    /** Czy liczyć powtórzenia. */
    val repCounting: Boolean = true,
    /** Czy wykrywać pauzy. */
    val pauseTracking: Boolean = false,
    /** Po takim czasie pauzy stoper zaczyna mrugać na czerwono (konwencja jak w [Stop.timeMillis]). */
    val pauseThresholdMillis: Int = DEFAULT_PAUSE_THRESHOLD_MILLIS,
    /** Czy po przekroczeniu progu pauzy odtworzyć sygnał dźwiękowy. */
    val pauseSoundAlert: Boolean = true,
    /**
     * Pomiar symetrii lewej i prawej strony – wymaga dwóch aktywnych modułów GIMU.
     * Domyślnie `false`, więc szablony bez tego pola wczytują się bez migracji.
     */
    val symmetryTracking: Boolean = false,
    /** Zaawansowane parametry analizy ruchu; `null` = wartości domyślne (patrz [AdvancedTrackingSettings]). */
    val advanced: AdvancedTrackingSettings? = null,
    /**
     * Odliczanie przed każdą serią (s) – czas na wyjęcie i ustawienie sztangi. Po nim zawsze jest kalibracja w bezruchu.
     * 0 = kalibracja od razu po „Rozpocznij serię”.
     */
    val prepCountdownSeconds: Int = 0,
    /** Sygnały dźwiękowe odliczania i kalibracji (sygnał pauzy ma osobny przełącznik [pauseSoundAlert]). */
    val preparationSounds: Boolean = true,
) : ExerciseStep {

    /** Parametry analizy do użycia – zapisane albo domyślne, przycięte do dozwolonych zakresów. */
    val effectiveAdvanced: AdvancedTrackingSettings
        get() = (advanced ?: AdvancedTrackingSettings()).coerced()

    /** Czy szablon mierzy cokolwiek. */
    val hasAnyMeasurement: Boolean
        get() = movementDynamics || repCounting || pauseTracking || symmetryTracking

    /** Statystyki, które użytkownik chce widzieć na podglądzie na żywo i w podsumowaniach. */
    val visibleStatistics: Set<MotionAnalysis>
        get() = buildSet {
            if (movementDynamics) add(MotionAnalysis.DYNAMICS)
            if (repCounting) add(MotionAnalysis.REPS)
            if (pauseTracking) add(MotionAnalysis.PAUSES)
            if (symmetryTracking) add(MotionAnalysis.SYMMETRY)
        }

    /**
     * Analizy, które muszą działać w trakcie serii – mogą być szersze niż [visibleStatistics]:
     * - symetria jest liczona dla każdego **zakończonego powtórzenia**, więc wymaga wykrywania powtórzeń,
     *   nawet gdy licznik powtórzeń jest ukryty;
     * - słupki „Lewe / Prawe” w trybie symetrii pokazują przyspieszenie każdego modułu, więc potrzebna jest dynamika.
     */
    val requiredAnalyses: Set<MotionAnalysis>
        get() = buildSet {
            addAll(visibleStatistics)
            if (symmetryTracking) {
                add(MotionAnalysis.REPS)
                add(MotionAnalysis.DYNAMICS)
            }
        }

    /** Ile aktywnych modułów GIMU potrzeba, żeby rozpocząć ćwiczenie. */
    val requiredActiveDevices: Int
        get() = if (symmetryTracking) SYMMETRY_DEVICE_COUNT else 1

    /** Wartości domyślne i ograniczenia ustawień. */
    companion object {
        /** Domyślny próg pauzy (ms). */
        const val DEFAULT_PAUSE_THRESHOLD_MILLIS = 5_000
        /** Dozwolony zakres progu pauzy w edytorze (s). */
        val PAUSE_THRESHOLD_SECONDS_RANGE = 1..600
        /** Liczba modułów wymagana do pomiaru symetrii. */
        const val SYMMETRY_DEVICE_COUNT = 2
    }
}

/** Rodzaje analizy ruchu wykonywanej w trakcie serii. */
enum class MotionAnalysis {
    REPS,
    DYNAMICS,
    PAUSES,
    SYMMETRY,
}
