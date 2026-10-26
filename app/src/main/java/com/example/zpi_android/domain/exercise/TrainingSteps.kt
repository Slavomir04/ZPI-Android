package com.example.zpi_android.domain.exercise

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Kroki opisujące PLAN TRENINGU w szablonie.
 *
 * To kolejne implementacje istniejącego `sealed interface ExerciseStep` (obok Stop i Movement).
 * Dzięki temu trafiają do tej samej kolumny `sequence_json` w EXERCISE_TEMPLATE –
 * repozytorium PowerSync i baza Supabase nie wymagają żadnych zmian.
 *
 * Uwaga: kotlinx.serialization pozwala trzymać podklasy sealed interface w osobnym pliku,
 * o ile są w tym samym pakiecie i module – serializer polimorficzny zbiera je automatycznie.
 */

/** Jedna seria: planowana liczba powtórzeń i ciężar. `null` = nie określono (np. ćwiczenie z masą ciała). */
@Serializable
@SerialName("Set")
data class SetStep(
    val reps: Int? = null,
    val weightKg: Double? = null,
) : ExerciseStep

/**
 * Które parametry ruchu są mierzone i pokazywane na żywo w trakcie serii.
 * Występuje raz w sekwencji szablonu (na początku).
 */
@Serializable
@SerialName("TrackingSettings")
data class TrackingSettingsStep(
    val movementDynamics: Boolean = true,
    val repCounting: Boolean = true,
    val pauseTracking: Boolean = false,
    /** Po takim czasie pauzy stoper zaczyna mrugać na czerwono (konwencja jak w [Stop.timeMillis]). */
    val pauseThresholdMillis: Int = DEFAULT_PAUSE_THRESHOLD_MILLIS,
    /** Czy po przekroczeniu progu pauzy odtworzyć sygnał dźwiękowy. */
    val pauseSoundAlert: Boolean = true,
) : ExerciseStep {

    val hasAnyMeasurement: Boolean
        get() = movementDynamics || repCounting || pauseTracking

    companion object {
        const val DEFAULT_PAUSE_THRESHOLD_MILLIS = 5_000
        val PAUSE_THRESHOLD_SECONDS_RANGE = 1..600
    }
}
