package com.example.zpi_android.ui.exercise

import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep

/*
 * Funkcje formatujące dane ćwiczeń do wyświetlenia. Wspólne dla listy szablonów,
 * edytora i ekranu treningu. `String.format` używa języka telefonu, więc w Polsce
 * separatorem dziesiętnym będzie przecinek („62,5 kg”).
 */

/** 60.0 → „60”, 62.5 → „62,5”, 61.25 → „61,25”. */
fun formatWeight(kg: Double): String =
    "%.2f".format(kg).trimEnd('0').trimEnd(',', '.')

/** Krótki opis planu serii: „8 × 60 kg”, „12 powt.”, „40 kg” albo „bez założeń”. */
fun SetStep.describe(): String = when {
    reps != null && weightKg != null -> "$reps × ${formatWeight(weightKg)} kg"
    reps != null -> "$reps powt."
    weightKg != null -> "${formatWeight(weightKg)} kg"
    else -> "bez założeń"
}

/** „1 seria”, „3 serie”, „5 serii”, „22 serie”. */
fun setsCountLabel(count: Int): String =
    "$count ${polishPlural(count, one = "seria", few = "serie", many = "serii")}"

fun polishPlural(count: Int, one: String, few: String, many: String): String {
    val lastDigit = count % 10
    val lastTwoDigits = count % 100
    return when {
        count == 1 -> one
        lastDigit in 2..4 && lastTwoDigits !in 12..14 -> few
        else -> many
    }
}

/** Próg pauzy w sekundach do wyświetlenia: 5000 → „5”, 2500 → „2,5”. */
fun formatSeconds(millis: Int): String = formatWeight(millis / 1000.0)

/** Etykiety mierzonych parametrów do „pigułek”. */
fun TrackingSettingsStep.labels(): List<String> = buildList {
    if (movementDynamics) add("Dynamika")
    if (repCounting) add("Powtórzenia")
    if (pauseTracking) add("Pauza ≥ ${formatSeconds(pauseThresholdMillis)} s" + if (pauseSoundAlert) " · dźwięk" else "")
}

/** 95 000 ms → „01:35”. */
fun formatClock(millis: Long): String {
    val totalSeconds = millis / 1000
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/** Czas pauzy z dokładnością do 0,1 s („4,2 s”), powyżej minuty jako zegar („01:05”). */
fun formatPause(millis: Long): String =
    if (millis < 60_000) "%.1f s".format(millis / 1000.0) else formatClock(millis)

/** Przyspieszenie z jednym miejscem po przecinku („4,7”). */
fun formatAcceleration(metersPerSecondSquared: Float): String = "%.1f".format(metersPerSecondSquared)
