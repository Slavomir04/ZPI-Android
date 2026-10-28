package com.example.zpi_android.ui.history

import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.totals
import com.example.zpi_android.ui.exercise.normalizedForSearch
import com.example.zpi_android.ui.exercise.summary.repsMismatch
import com.example.zpi_android.ui.statistics.localDate
import com.example.zpi_android.ui.statistics.weekStart
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Historia treningów – czyste funkcje (bez Androida): co pokazać, jak pogrupować, co napisać w wierszu.
 */

/**
 * Czy trening ma sens na liście. Ukrywamy ćwiczenia porzucone przed pierwszą serią (sesja zapisuje wiersz
 * już przy otwarciu treningu). Zostają: treningi z seriami oraz zakończone treningi bez wyników.
 */
fun HistoryEntry.isVisibleInHistory(): Boolean {
    val result = result ?: return status == Exercise.Status.FINISHED
    return result.sets.isNotEmpty()
}

/** Wyszukiwanie po nazwie – odporne na wielkość liter i polskie znaki (jak na liście szablonów). */
fun List<HistoryEntry>.matching(query: String): List<HistoryEntry> {
    val needle = query.normalizedForSearch()
    return if (needle.isEmpty()) this else filter { it.name.normalizedForSearch().contains(needle) }
}

/**
 * Jeden dzień na liście: nagłówek i treningi z tego dnia (od najnowszego).
 *
 * @property date dzień kalendarzowy
 * @property label nagłówek dnia ([dayLabel])
 * @property entries treningi z tego dnia, od najnowszego
 */
data class HistoryDay(val date: LocalDate, val label: String, val entries: List<HistoryEntry>)

/** Grupuje po dniu kalendarzowym: „Dziś”, „Wczoraj”, „poniedziałek, 20 października” (z rokiem, gdy inny niż bieżący). */
fun List<HistoryEntry>.groupByDay(nowEpochMs: Long, zone: ZoneId): List<HistoryDay> {
    val today = localDate(nowEpochMs, zone)
    return sortedByDescending { it.startedAtEpochMs }
        .groupBy { localDate(it.startedAtEpochMs, zone) }
        .map { (date, entries) -> HistoryDay(date, dayLabel(date, today), entries) }
}

/** Nagłówek dnia: „Dziś”, „Wczoraj” albo data (z rokiem, gdy inny niż bieżący). */
fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Dziś"
    today.minusDays(1) -> "Wczoraj"
    else -> date.format(if (date.year == today.year) DAY_FORMAT else DAY_WITH_YEAR_FORMAT)
}

/** Co pokazać w wierszu Historii – policzone raz, bez logiki w Compose. */
data class HistoryRowSummary(
    /** Liczba serii. */
    val sets: Int,
    /** Suma powtórzeń z uwzględnieniem korekt; `null` = nie liczono powtórzeń. */
    val reps: Int?,
    /** Podniesiony ciężar (kg); `null` = brak ciężaru w seriach. */
    val volumeKg: Double?,
    /** Średnia symetria (%); `null` = nie mierzono. */
    val symmetryPercent: Double?,
    /** Czy symetria pochodzi z modułu testowego. */
    val symmetryIsTest: Boolean,
    /** Seria z liczbą powtórzeń różną od planu, której użytkownik nie rozstrzygnął. */
    val needsRepsCheck: Boolean,
    /** Czy trening ma zapisany wynik. */
    val hasResult: Boolean,
    /** Czy trening nie został zakończony. */
    val inProgress: Boolean,
)

/** Liczy dane wiersza Historii z wyniku treningu (z uwzględnieniem korekt). */
fun HistoryEntry.rowSummary(): HistoryRowSummary {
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

/** Liczba treningów w bieżącym tygodniu (od poniedziałku). */
fun List<HistoryEntry>.countThisWeek(nowEpochMs: Long, zone: ZoneId): Int {
    val week = weekStart(localDate(nowEpochMs, zone))
    return count { !localDate(it.startedAtEpochMs, zone).isBefore(week) }
}

private val POLISH = Locale.forLanguageTag("pl-PL")
private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", POLISH)
private val DAY_WITH_YEAR_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", POLISH)
