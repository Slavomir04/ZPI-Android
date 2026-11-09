package com.example.zpi_android.ui.exercise

import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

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

/** Polska odmiana rzeczownika po liczebniku: 1 → [one], 2–4 (bez 12–14) → [few], pozostałe → [many]. */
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
    if (symmetryTracking) add("Symetria · 2 moduły")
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

/** Prędkość w m/s z dwoma miejscami po przecinku, np. „0.84” (bez jednostki). */
fun formatVelocity(metersPerSecond: Float): String = "%.2f".format(metersPerSecond)

/**
 * Kiedy ostatnio uruchomiono szablon: „dziś”, „wczoraj”, „3 dni temu”, a starsze jako data („12.10.2026”).
 * Liczone w dniach kalendarzowych strefy telefonu, nie w pełnych dobach.
 */
@OptIn(ExperimentalTime::class)
fun formatLastRun(lastRun: Instant, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
    val runDate = java.time.Instant.ofEpochMilli(lastRun.toEpochMilliseconds()).atZone(zone).toLocalDate()
    val today = java.time.Instant.ofEpochMilli(now.toEpochMilliseconds()).atZone(zone).toLocalDate()
    return when (val days = ChronoUnit.DAYS.between(runDate, today)) {
        0L -> "dziś"
        1L -> "wczoraj"
        in 2L..6L -> "$days dni temu"
        else -> runDate.format(DATE_FORMAT)
    }
}

/** „1 raz”, „3 razy”. */
fun timesLabel(count: Int): String = if (count == 1) "1 raz" else "$count razy"

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

/** Podniesiony ciężar: „1240 kg”, „62,5 kg”. */
fun formatVolume(kg: Double): String = "${formatWeight(kg)} kg"

/** „92 %” (średnie zaokrąglone do liczby całkowitej). */
fun formatPercent(value: Double): String = "%.0f %%".format(value)

/** „przewaga lewej” / „przewaga prawej” / „pełna symetria”. */
fun dominantSideLabel(side: com.example.zpi_android.domain.exercise.BodySide?): String = when (side) {
    com.example.zpi_android.domain.exercise.BodySide.LEFT -> "przewaga lewej"
    com.example.zpi_android.domain.exercise.BodySide.RIGHT -> "przewaga prawej"
    null -> "pełna symetria"
}

/** „27.10.2026, 14:05” w strefie telefonu. */
fun formatDateTime(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    java.time.Instant.ofEpochMilli(epochMs).atZone(zone).format(DATE_TIME_FORMAT)

private val DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm")
