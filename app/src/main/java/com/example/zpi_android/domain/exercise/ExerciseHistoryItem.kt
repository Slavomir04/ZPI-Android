package com.example.zpi_android.domain.exercise

import kotlin.time.Instant

/**
 * Lekki rekord wykonanego ćwiczenia przeznaczony dla Historii, Statystyk i list szablonów.
 *
 * Nie zawiera surowych próbek IMU, pełnej sekwencji szablonu ani przypisanych urządzeń. Wynik pozostaje
 * dostępny, ponieważ listy i statystyki obliczają z niego serie, powtórzenia, objętość i symetrię.
 */
data class ExerciseHistoryItem(
    val id: String,
    val name: String,
    val templateId: String,
    val startedAt: Instant,
    val status: Exercise.Status,
    val templateDeleted: Boolean,
    val result: ExerciseResult?,
)

/** Reaktywny fragment lekkiej historii. [hasMore] informuje UI, czy może zwiększyć limit. */
data class ExerciseHistoryPage(
    val items: List<ExerciseHistoryItem>,
    val hasMore: Boolean,
)

/** Liczniki całej widocznej historii, niezależne od aktualnie załadowanej strony. */
data class ExerciseHistoryCounts(
    val total: Int,
    val thisWeek: Int,
)

/** Tworzy lekki rekord z pełnego modelu; używane przez domyślne implementacje repozytoriów i atrapy testowe. */
fun Exercise.toHistoryItem(): ExerciseHistoryItem? = id?.let { exerciseId ->
    ExerciseHistoryItem(
        id = exerciseId,
        name = name,
        templateId = exerciseTemplate.id,
        startedAt = result?.startedAtEpochMs?.let(Instant::fromEpochMilliseconds) ?: createdAt,
        status = status,
        templateDeleted = exerciseTemplate.deletedAt != null,
        result = result,
    )
}
