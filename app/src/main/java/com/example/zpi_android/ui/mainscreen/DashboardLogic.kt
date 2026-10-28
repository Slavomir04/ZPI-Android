package com.example.zpi_android.ui.mainscreen

import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.totals
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.ui.exercise.TemplateListItem
import com.example.zpi_android.ui.exercise.TemplateUsage
import com.example.zpi_android.ui.exercise.orderTemplates
import com.example.zpi_android.ui.statistics.localDate
import com.example.zpi_android.ui.statistics.weekStart
import java.time.ZoneId
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/*
 * Ekran Start – czyste funkcje (bez Androida), testowane zwykłym JUnit.
 */

/** Bieżący tydzień (od poniedziałku) w liczbach. */
data class WeekSummary(
    /** Liczba treningów w tygodniu. */
    val trainings: Int,
    /** Liczba serii w tygodniu. */
    val sets: Int,
    /** `null` = w żadnym treningu nie znamy ciężaru. */
    val volumeKg: Double?,
    /** Czy w tygodniu są dane testowe – ekran pokazuje wtedy oznaczenie „SYMULACJA”. */
    val includesSimulated: Boolean,
)

/** Podsumowanie bieżącego tygodnia (od poniedziałku) w strefie [zone]. */
fun weekSummary(entries: List<HistoryEntry>, nowEpochMs: Long, zone: ZoneId): WeekSummary {
    val week = weekStart(localDate(nowEpochMs, zone))
    val thisWeek = entries.filter { !localDate(it.startedAtEpochMs, zone).isBefore(week) && !it.result?.sets.isNullOrEmpty() }
    val totals = thisWeek.mapNotNull { it.result?.totals() }
    val volumes = totals.mapNotNull { it.totalVolumeKg }
    return WeekSummary(
        trainings = thisWeek.size,
        sets = totals.sumOf { it.setCount },
        volumeKg = volumes.takeIf { it.isNotEmpty() }?.sum(),
        includesSimulated = thisWeek.any { it.isSimulated },
    )
}

/**
 * Szablony do szybkiego startu: tylko własne (udostępnione trzeba najpierw skopiować), w kolejności z listy
 * szablonów – ostatnio używane na górze, potem najnowsze. Usunięte szablony nie przychodzą z repozytorium,
 * a wymyślone szablony generatora danych testowych nie istnieją w nim wcale, więc tu nie trafią.
 */
@OptIn(ExperimentalTime::class)
fun quickStartTemplates(
    templates: List<ExerciseTemplate>,
    entries: List<HistoryEntry>,
    userId: String?,
    limit: Int = QUICK_START_LIMIT,
): List<TemplateListItem> {
    if (userId == null) return emptyList()
    val usage = entries.filterNot { it.isGenerated }.groupBy { it.templateId }.mapValues { (_, runs) ->
        TemplateUsage(lastRunAt = Instant.fromEpochMilliseconds(runs.maxOf { it.startedAtEpochMs }), runCount = runs.size)
    }
    val owned = templates.filter { it.userId == userId }.map { template ->
        TemplateListItem(template = template, plan = template.trainingPlan(), isOwned = true, usage = usage[template.id])
    }
    return orderTemplates(owned, query = "").take(limit)
}

/** Liczba szablonów w sekcji szybkiego startu. */
const val QUICK_START_LIMIT = 3
