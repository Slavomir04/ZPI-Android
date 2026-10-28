package com.example.zpi_android.ui.statistics

import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.totals
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/*
 * Statystyki liczone z historii – czyste funkcje (bez Androida), testowane zwykłym JUnit.
 *
 * Zasady (takie same jak w podsumowaniu ćwiczenia):
 * - liczą się tylko treningi z co najmniej jedną serią,
 * - powtórzenia i ciężar zawsze z uwzględnieniem korekt (effectiveReps / effectiveWeightKg),
 * - `null` = parametr nie był mierzony – wykres go pomija, zamiast pokazywać zero.
 */

/**
 * Zakres czasu w Statystykach.
 *
 * @property label nazwa zakresu w UI
 * @property days liczba dni wstecz; `null` = cała historia
 */
enum class StatsRange(val label: String, val days: Long?) {
    DAYS_30("30 dni", 30),
    DAYS_90("90 dni", 90),
    ALL("Całość", null),
}

/**
 * Jeden tydzień (od poniedziałku) w przeglądzie.
 *
 * @property weekStart poniedziałek tygodnia
 * @property trainings liczba treningów
 * @property volumeKg podniesiony ciężar (kg)
 */
data class WeekBucket(val weekStart: LocalDate, val trainings: Int, val volumeKg: Double)

/** Przegląd zakresu: sumy oraz treningi i ciężar w kolejnych tygodniach. */
data class StatsOverview(
    /** Liczba treningów w zakresie. */
    val trainings: Int,
    /** Liczba serii w zakresie. */
    val sets: Int,
    /** Suma powtórzeń z uwzględnieniem korekt; `null` = nie liczono powtórzeń. */
    val reps: Int?,
    /** Podniesiony ciężar (kg); `null` = brak ciężaru w seriach. */
    val volumeKg: Double?,
    /** Kolejne tygodnie zakresu – także puste (0), żeby przerwy w treningach było widać. */
    val weeks: List<WeekBucket>,
    /** W zakresie są dane testowe – ekran pokazuje oznaczenie „SYMULACJA”. */
    val includesSimulated: Boolean,
)

/**
 * Szablon do wyboru w „Postępie” – z historii, więc także usunięte i z generatora.
 *
 * @property templateId identyfikator szablonu
 * @property name nazwa szablonu z ostatniego treningu
 * @property trainings liczba treningów tego szablonu
 * @property lastAtEpochMs początek ostatniego treningu (ms od epoki Unix)
 */
data class TemplateOption(val templateId: String, val name: String, val trainings: Int, val lastAtEpochMs: Long)

/** Jeden trening na wykresach postępu. */
data class ProgressPoint(
    /** Identyfikator ćwiczenia. */
    val exerciseId: String,
    /** Początek treningu (ms od epoki Unix). */
    val startedAtEpochMs: Long,
    /** Największy ciężar w treningu (kg). */
    val maxWeightKg: Double?,
    /** Podniesiony ciężar = suma powtórzeń × ciężar ze wszystkich serii. */
    val volumeKg: Double?,
    /** Suma powtórzeń z uwzględnieniem korekt; `null` = nie liczono powtórzeń. */
    val reps: Int?,
    /** Średnia symetria (%); `null` = nie mierzono. */
    val symmetryPercent: Double?,
)

/** Postęp jednego szablonu w zakresie. */
data class TemplateProgress(
    /** Identyfikator szablonu. */
    val templateId: String,
    /** Nazwa szablonu z najnowszego treningu. */
    val name: String,
    /** Ustawienia z najnowszego treningu – decydują, które wykresy mają sens. */
    val settings: TrackingSettingsStep,
    /** Od najstarszego do najnowszego. */
    val points: List<ProgressPoint>,
    /** Największy ciężar w zakresie (kg); `null` = brak danych. */
    val bestWeightKg: Double?,
    /** Największy podniesiony ciężar w jednym treningu (kg); `null` = brak danych. */
    val bestVolumeKg: Double?,
    /** Zmiana podniesionego ciężaru: pierwszy → ostatni trening w zakresie, w procentach. */
    val volumeChangePercent: Double?,
    /** Czy symetria pochodzi z modułu testowego. */
    val symmetryIsTest: Boolean,
    /** Czy wśród treningów są dane testowe – ekran pokazuje wtedy oznaczenie „SYMULACJA”. */
    val includesSimulated: Boolean,
)

/** Obliczenia Statystyk z listy treningów. */
object StatisticsCalculator {

    /** Treningi z wynikiem i co najmniej jedną serią, rozpoczęte w zakresie (licząc dniami kalendarza). */
    fun inRange(entries: List<HistoryEntry>, range: StatsRange, nowEpochMs: Long, zone: ZoneId): List<HistoryEntry> {
        val withSets = entries.filter { !it.result?.sets.isNullOrEmpty() }
        val days = range.days ?: return withSets
        val firstDay = localDate(nowEpochMs, zone).minusDays(days - 1)
        return withSets.filter { !localDate(it.startedAtEpochMs, zone).isBefore(firstDay) }
    }

    /** Przegląd zakresu: sumy i treningi/ciężar w kolejnych tygodniach. [entries] = wynik [inRange]. */
    fun overview(entries: List<HistoryEntry>, range: StatsRange, nowEpochMs: Long, zone: ZoneId): StatsOverview {
        val today = localDate(nowEpochMs, zone)
        val firstDay = when (val days = range.days) {
            null -> entries.minOfOrNull { localDate(it.startedAtEpochMs, zone) } ?: today
            else -> today.minusDays(days - 1)
        }
        val byWeek = entries.groupBy { weekStart(localDate(it.startedAtEpochMs, zone)) }
        val weeks = generateSequence(weekStart(firstDay)) { it.plusWeeks(1) }
            .takeWhile { !it.isAfter(today) }
            .map { week ->
                val inWeek = byWeek[week].orEmpty()
                WeekBucket(week, inWeek.size, inWeek.sumOf { it.result?.totals()?.totalVolumeKg ?: 0.0 })
            }
            .toList()
        val totals = entries.mapNotNull { it.result?.totals() }
        val reps = totals.mapNotNull { it.totalReps }
        val volumes = totals.mapNotNull { it.totalVolumeKg }
        return StatsOverview(
            trainings = entries.size,
            sets = totals.sumOf { it.setCount },
            reps = reps.takeIf { it.isNotEmpty() }?.sum(),
            volumeKg = volumes.takeIf { it.isNotEmpty() }?.sum(),
            weeks = weeks,
            includesSimulated = entries.any { it.isSimulated },
        )
    }

    /** Szablony obecne w historii, od ostatnio trenowanego. */
    fun templateOptions(entries: List<HistoryEntry>): List<TemplateOption> =
        entries.groupBy { it.templateId }.map { (templateId, runs) ->
            val latest = runs.maxBy { it.startedAtEpochMs }
            TemplateOption(templateId, latest.name, runs.size, latest.startedAtEpochMs)
        }.sortedByDescending { it.lastAtEpochMs }

    /** Postęp jednego szablonu. `null` = brak treningów tego szablonu w [entries]. */
    fun progress(entries: List<HistoryEntry>, templateId: String): TemplateProgress? {
        val runs = entries.filter { it.templateId == templateId && it.result != null }.sortedBy { it.startedAtEpochMs }
        if (runs.isEmpty()) return null
        val points = runs.map { entry ->
            val result = entry.result!!
            val totals = result.totals()
            ProgressPoint(
                exerciseId = entry.exerciseId,
                startedAtEpochMs = entry.startedAtEpochMs,
                maxWeightKg = result.sets.mapNotNull { it.effectiveWeightKg }.maxOrNull(),
                volumeKg = totals.totalVolumeKg,
                reps = totals.totalReps,
                symmetryPercent = totals.meanSymmetryPercent,
            )
        }
        val volumes = points.mapNotNull { it.volumeKg }
        val change = if (volumes.size >= 2 && volumes.first() > 0) (volumes.last() - volumes.first()) / volumes.first() * 100 else null
        return TemplateProgress(
            templateId = templateId,
            name = runs.last().name,
            settings = runs.last().result!!.template.settings,
            points = points,
            bestWeightKg = points.mapNotNull { it.maxWeightKg }.maxOrNull(),
            bestVolumeKg = volumes.maxOrNull(),
            volumeChangePercent = change,
            symmetryIsTest = runs.any { run -> run.result!!.sets.any { it.symmetry?.isTestResult == true } },
            includesSimulated = runs.any { it.isSimulated },
        )
    }
}

/** Data kalendarzowa w strefie telefonu. */
fun localDate(epochMs: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

/** Poniedziałek tygodnia, do którego należy [date]. */
fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
