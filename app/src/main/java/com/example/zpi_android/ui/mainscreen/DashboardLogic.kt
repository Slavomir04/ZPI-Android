package com.example.zpi_android.ui.mainscreen

import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.totals
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.ui.exercise.TemplateListItem
import com.example.zpi_android.ui.exercise.TemplateUsage
import com.example.zpi_android.ui.exercise.orderTemplates
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.ui.history.isSimulated
import com.example.zpi_android.ui.history.startedAtEpochMs
import com.example.zpi_android.ui.history.localDate
import com.example.zpi_android.ui.history.weekStart
import java.time.ZoneId
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

data class WeekSummary(
    val trainings: Int,
    val sets: Int,
    val volumeKg: Double?,
    val includesSimulated: Boolean,
)

fun weekSummary(entries: List<Exercise>, nowEpochMs: Long, zone: ZoneId): WeekSummary {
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

// Tylko własne szablony – udostępniony trzeba najpierw skopiować.
@OptIn(ExperimentalTime::class)
fun quickStartTemplates(
    templates: List<ExerciseTemplate>,
    entries: List<Exercise>,
    userId: String?,
    limit: Int = QUICK_START_LIMIT,
): List<TemplateListItem> {
    if (userId == null) return emptyList()
    val usage = entries.groupBy { it.templateId }.mapValues { (_, runs) ->
        TemplateUsage(lastRunAt = Instant.fromEpochMilliseconds(runs.maxOf { it.startedAtEpochMs }), runCount = runs.size)
    }
    val owned = templates.filter { it.userId == userId }.map { template ->
        TemplateListItem(template = template, plan = template.trainingPlan(), isOwned = true, usage = usage[template.id])
    }
    return orderTemplates(owned, query = "").take(limit)
}

const val QUICK_START_LIMIT = 3
