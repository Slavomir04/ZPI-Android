package com.example.zpi_android.ui.history

import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.totals
import com.example.zpi_android.ui.exercise.summary.repsMismatch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

data class HistoryDay(val date: LocalDate, val label: String, val entries: List<Exercise>)

fun List<Exercise>.groupByDay(nowEpochMs: Long, zone: ZoneId): List<HistoryDay> {
    val today = localDate(nowEpochMs, zone)
    return sortedWith(compareByDescending<Exercise> { it.startedAtEpochMs }.thenBy { it.id })
        .groupBy { localDate(it.startedAtEpochMs, zone) }
        .map { (date, entries) -> HistoryDay(date, dayLabel(date, today), entries) }
}

fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Dziś"
    today.minusDays(1) -> "Wczoraj"
    else -> date.format(if (date.year == today.year) DAY_FORMAT else DAY_WITH_YEAR_FORMAT)
}

data class HistoryRowSummary(
    val sets: Int,
    val reps: Int?,
    val volumeKg: Double?,
    val symmetryPercent: Double?,
    val symmetryIsTest: Boolean,
    // Seria z liczbą powtórzeń różną od planu, której użytkownik nie rozstrzygnął.
    val needsRepsCheck: Boolean,
    val hasResult: Boolean,
    val inProgress: Boolean,
)

fun Exercise.rowSummary(): HistoryRowSummary {
    val result = result
    val totals = result?.totals()
    return HistoryRowSummary(
        sets = totals?.setCount ?: 0,
        reps = totals?.totalReps,
        volumeKg = totals?.totalVolumeKg,
        symmetryPercent = totals?.meanSymmetryPercent,
        symmetryIsTest = totals?.symmetryIsTest == true,
        needsRepsCheck = result?.sets?.any { it.repsMismatch(result.template.settings) != null } == true,
        hasResult = result != null,
        inProgress = status == Exercise.Status.IN_PROGRESS,
    )
}

fun localDate(epochMs: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

private val POLISH = Locale.forLanguageTag("pl-PL")
private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", POLISH)
private val DAY_WITH_YEAR_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", POLISH)
