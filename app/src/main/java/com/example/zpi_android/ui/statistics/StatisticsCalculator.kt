package com.example.zpi_android.ui.statistics

import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.totals
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.ui.history.isSimulated
import com.example.zpi_android.ui.history.startedAtEpochMs
import com.example.zpi_android.ui.history.localDate
import com.example.zpi_android.ui.history.weekStart
import java.time.LocalDate
import java.time.ZoneId

// Liczą się tylko treningi z co najmniej jedną serią, powtórzenia i ciężar zawsze z korektami,
// a `null` oznacza parametr niemierzony – wykres go pomija, zamiast pokazywać zero.

enum class StatsRange(val label: String, val days: Long?) {
    DAYS_30("30 dni", 30),
    DAYS_90("90 dni", 90),
    ALL("Całość", null),
}

data class WeekBucket(val weekStart: LocalDate, val trainings: Int, val volumeKg: Double)

data class StatsOverview(
    val trainings: Int,
    val sets: Int,
    val reps: Int?,
    val volumeKg: Double?,
    // Także puste tygodnie (0), żeby przerwy w treningach było widać.
    val weeks: List<WeekBucket>,
    val includesSimulated: Boolean,
)

data class TemplateOption(val templateId: String, val name: String, val trainings: Int, val lastAtEpochMs: Long)

data class ProgressPoint(
    val exerciseId: String,
    val startedAtEpochMs: Long,
    val maxWeightKg: Double?,
    val volumeKg: Double?,
    val reps: Int?,
    val symmetryPercent: Double?,
)

data class TemplateProgress(
    val templateId: String,
    val name: String,
    // Ustawienia z najnowszego treningu decydują, które wykresy mają sens.
    val settings: TrackingSettingsStep,
    val points: List<ProgressPoint>,
    val bestWeightKg: Double?,
    val bestVolumeKg: Double?,
    val volumeChangePercent: Double?,
    val symmetryIsTest: Boolean,
    val includesSimulated: Boolean,
)

object StatisticsCalculator {

    fun inRange(entries: List<Exercise>, range: StatsRange, nowEpochMs: Long, zone: ZoneId): List<Exercise> {
        val withSets = entries.filter { !it.result?.sets.isNullOrEmpty() }
        val days = range.days ?: return withSets
        val firstDay = localDate(nowEpochMs, zone).minusDays(days - 1)
        return withSets.filter { !localDate(it.startedAtEpochMs, zone).isBefore(firstDay) }
    }

    fun overview(entries: List<Exercise>, range: StatsRange, nowEpochMs: Long, zone: ZoneId): StatsOverview {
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

    fun templateOptions(entries: List<Exercise>): List<TemplateOption> =
        entries.groupBy { it.templateId }.map { (templateId, runs) ->
            val latest = runs.maxBy { it.startedAtEpochMs }
            TemplateOption(templateId, latest.name, runs.size, latest.startedAtEpochMs)
        }.sortedByDescending { it.lastAtEpochMs }

    fun progress(entries: List<Exercise>, templateId: String): TemplateProgress? {
        val runs = entries.filter { it.templateId == templateId && it.result != null }.sortedBy { it.startedAtEpochMs }
        if (runs.isEmpty()) return null
        val points = runs.map { entry ->
            val result = entry.result!!
            val totals = result.totals()
            ProgressPoint(
                exerciseId = requireNotNull(entry.id),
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
