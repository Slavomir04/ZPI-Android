package com.example.zpi_android.ui.exercise

import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

// String.format używa języka telefonu, więc w Polsce separatorem jest przecinek: 62.5 → „62,5”.
fun formatWeight(kg: Double): String =
    "%.2f".format(kg).trimEnd('0').trimEnd(',', '.')

fun SetStep.describe(): String = when {
    reps != null && weightKg != null -> "$reps × ${formatWeight(weightKg)} kg"
    reps != null -> "$reps powt."
    weightKg != null -> "${formatWeight(weightKg)} kg"
    else -> "bez założeń"
}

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

fun formatSeconds(millis: Int): String = formatWeight(millis / 1000.0)

fun TrackingSettingsStep.labels(): List<String> = buildList {
    if (movementDynamics) add("Dynamika")
    if (repCounting) add("Powtórzenia")
    if (pauseTracking) add("Pauza ≥ ${formatSeconds(pauseThresholdMillis)} s" + if (pauseSoundAlert) " · dźwięk" else "")
    if (symmetryTracking) add("Symetria · 2 moduły")
}

// Liczone w dniach kalendarzowych strefy telefonu, nie w pełnych dobach.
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

fun timesLabel(count: Int): String = if (count == 1) "1 raz" else "$count razy"

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
