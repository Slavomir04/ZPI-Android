package com.example.zpi_android.ui.exercise

import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseHistoryItem
import java.text.Normalizer
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/*
 * Wyszukiwanie i kolejność na liście szablonów – czyste funkcje, łatwe do przetestowania bez Androida.
 */

/**
 * Kiedy i ile razy uruchomiono ćwiczenie z danego szablonu.
 *
 * @property lastRunAt chwila ostatniego uruchomienia
 * @property runCount liczba uruchomień
 */
@OptIn(ExperimentalTime::class)
data class TemplateUsage(val lastRunAt: Instant, val runCount: Int)

/** Zbiera użycie szablonów z historii ćwiczeń (każde rozpoczęte ćwiczenie liczy się jako uruchomienie). */
@OptIn(ExperimentalTime::class)
fun templateUsage(exercises: List<Exercise>): Map<String, TemplateUsage> =
    exercises.groupBy { it.exerciseTemplate.id }.mapValues { (_, runs) ->
        TemplateUsage(lastRunAt = runs.maxOf { it.createdAt }, runCount = runs.size)
    }

/** Lekki wariant [templateUsage], niewymagający pełnych ćwiczeń ani ich danych pomiarowych. */
@OptIn(ExperimentalTime::class)
fun historyTemplateUsage(exercises: List<ExerciseHistoryItem>): Map<String, TemplateUsage> =
    exercises.groupBy { it.templateId }.mapValues { (_, runs) ->
        TemplateUsage(lastRunAt = runs.maxOf { it.startedAt }, runCount = runs.size)
    }

/**
 * Filtruje po nazwie i ustala kolejność:
 * 1. szablony już uruchamiane – od ostatnio użytego,
 * 2. nieuruchamiane – od najnowszego (data utworzenia).
 * Przy remisie decyduje nazwa, żeby kolejność nie „skakała” między odświeżeniami.
 */
@OptIn(ExperimentalTime::class)
fun orderTemplates(items: List<TemplateListItem>, query: String): List<TemplateListItem> {
    val needle = query.normalizedForSearch()
    val matching = if (needle.isEmpty()) items else items.filter { it.template.name.normalizedForSearch().contains(needle) }
    val (used, unused) = matching.partition { it.usage != null }
    return used.sortedWith(compareByDescending<TemplateListItem> { it.usage!!.lastRunAt }.thenBy { it.template.name.lowercase() }) +
        unused.sortedWith(compareByDescending<TemplateListItem> { it.template.createdAt }.thenBy { it.template.name.lowercase() })
}

/**
 * Wyszukiwanie odporne na wielkość liter i polskie znaki: „przysiad” znajdzie „Przysiąd”,
 * a „wioslo” – „Wiosłowanie”.
 */
fun String.normalizedForSearch(): String =
    Normalizer.normalize(trim().lowercase(), Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .replace('ł', 'l')
        .replace(WHITESPACE, " ")

private val DIACRITICS = Regex("\\p{Mn}+")
private val WHITESPACE = Regex("\\s+")
