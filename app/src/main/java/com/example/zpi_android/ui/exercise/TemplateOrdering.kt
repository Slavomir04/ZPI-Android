package com.example.zpi_android.ui.exercise

import com.example.zpi_android.domain.exercise.Exercise
import java.text.Normalizer
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
data class TemplateUsage(val lastRunAt: Instant, val runCount: Int)

@OptIn(ExperimentalTime::class)
fun templateUsage(exercises: List<Exercise>): Map<String, TemplateUsage> =
    exercises.groupBy { it.exerciseTemplate.id }.mapValues { (_, runs) ->
        TemplateUsage(lastRunAt = runs.maxOf { it.createdAt }, runCount = runs.size)
    }

/**
 * Najpierw szablony już uruchamiane (od ostatnio użytego), potem pozostałe (od najnowszego).
 * Przy remisie decyduje nazwa, żeby kolejność nie zmieniała się między odświeżeniami.
 */
@OptIn(ExperimentalTime::class)
fun orderTemplates(items: List<TemplateListItem>, query: String): List<TemplateListItem> {
    val needle = query.normalizedForSearch()
    val matching = if (needle.isEmpty()) items else items.filter { it.template.name.normalizedForSearch().contains(needle) }
    val (used, unused) = matching.partition { it.usage != null }
    return used.sortedWith(compareByDescending<TemplateListItem> { it.usage!!.lastRunAt }.thenBy { it.template.name.lowercase() }) +
        unused.sortedWith(compareByDescending<TemplateListItem> { it.template.createdAt }.thenBy { it.template.name.lowercase() })
}

// „przysiad” znajdzie „Przysiąd”, a „wioslo” – „Wiosłowanie”.
fun String.normalizedForSearch(): String =
    Normalizer.normalize(trim().lowercase(), Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .replace('ł', 'l')
        .replace(WHITESPACE, " ")

private val DIACRITICS = Regex("\\p{Mn}+")
private val WHITESPACE = Regex("\\s+")
