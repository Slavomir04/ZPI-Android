package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.pagination.Page
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Wykonane ćwiczenia (historia treningów).
 *
 * Szablony usuwane są miękko ([IExerciseTemplateRepository.deleteById]). Ćwiczenia wykonane na usuniętym
 * szablonie **zostają w historii**: wszystkie metody odczytu zwracają je dalej, z [Exercise.exerciseTemplate]
 * o niepustym `deletedAt` (UI pokazuje wtedy „szablon usunięty”). Można je też korygować i usuwać.
 * Nie da się natomiast rozpocząć nowego ćwiczenia na usuniętym szablonie.
 */
interface IExerciseRepository {

    /**
     * Upserts an exercise and its optional DATA record atomically.
     * Requires an existing exercise template owned by the signed-in user.
     * A **new** exercise requires an active (not deleted) template; an existing exercise can still be updated
     * after its template was deleted (e.g. a session finishing after the template was deleted on another device).
     * Shared templates must first be saved as an owned copy with a new id.
     * Ownership is checked against the stored template, not the object passed by the caller.
     * A null [Exercise.data] removes the DATA record; a non-null value with empty samples is saved.
     * @return the saved exercise id, generated when [Exercise.id] is null
     * @throws IllegalArgumentException if [exercise.createdAt] > [exercise.updatedAt]
     * @throws IllegalArgumentException if [exercise.exerciseTemplate.id] is not present in the database
     * @throws IllegalArgumentException if a new exercise refers to a deleted template
     */
    suspend fun upsert(exercise: Exercise): String

    /**
     * Gets a snapshot of an exercise owned by the signed-in user by its id.
     * Includes exercises whose template has been deleted.
     * @return null if the exercise does not exist
     */
    suspend fun getById(id: String): Exercise?

    /**
     * Gets a snapshot of all exercises owned by the signed-in user, newest first,
     * including exercises whose template has been deleted.
     * @return empty list if the user has no exercises
     */
    suspend fun getAll(): List<Exercise>

    /**
     * Gets a filtered page of the signed-in user's exercises with complete templates, devices, results and data.
     * Orders by start time descending, then exercise id ascending to keep pagination deterministic.
     */
    suspend fun search(
        filter: ExerciseFilter = ExerciseFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Page<List<Exercise>>

    /**
     * Emits the current exercise and subsequent changes, including its template, devices and data.
     * Follows the signed-in user and emits null when signed out or the exercise is unavailable.
     * Keeps emitting the exercise after its template gets deleted.
     */
    fun observeById(id: String): Flow<Exercise?>

    /**
     * Emits the current user's exercises and subsequent changes, newest first.
     * Includes changes to their templates, devices and data; emits an empty list when signed out.
     * Includes exercises whose template has been deleted.
     */
    fun observeAll(): Flow<List<Exercise>>

    /**
     * Emits a filtered page and subsequent changes to its exercises, results, templates, devices and data.
     */
    fun observeSearch(
        filter: ExerciseFilter = ExerciseFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Flow<Page<List<Exercise>>>

    /**
     * Lekki strumień dla Historii, Statystyk i listy szablonów.
     *
     * Domyślna implementacja zachowuje zgodność z prostymi repozytoriami. Implementacja bazodanowa powinna
     * nadpisać tę metodę zapytaniem, które nie odczytuje DATA, pełnego szablonu ani urządzeń.
     */
    fun observeHistoryItems(): Flow<List<ExerciseHistoryItem>> =
        observeAll().map { exercises -> exercises.mapNotNull { it.toHistoryItem() } }

    /**
     * Wykresy ćwiczenia z DATA ([ExerciseData.charts]); `null` = brak DATA albo starsze ćwiczenie bez wykresów.
     *
     * Domyślna implementacja czyta całe ćwiczenie. Implementacja bazodanowa powinna nadpisać ją zapytaniem
     * o samą kolumnę wykresów – starsze ćwiczenia mają w DATA duże surowe próbki, których tu nie potrzeba.
     */
    fun observeCharts(exerciseId: String): Flow<ExerciseCharts?> =
        observeById(exerciseId).map { it?.data?.charts }

    /** Lekki odpowiednik [observeById] dla ekranów podsumowania, które nie używają surowych próbek. */
    fun observeHistoryItemById(id: String): Flow<ExerciseHistoryItem?> =
        observeById(id).map { it?.toHistoryItem() }

    /**
     * Obserwuje lekką stronę rekordów pasujących do [nameQuery]. Implementacja bazodanowa pobiera
     * o jeden rekord więcej, aby ustalić [ExerciseHistoryPage.hasMore], ale nie materializuje dalszej historii.
     */
    fun observeHistoryPage(
        limit: Int,
        offset: Int = 0,
        nameQuery: String = "",
    ): Flow<ExerciseHistoryPage> {
        require(limit > 0) { "History page limit must be positive" }
        require(offset >= 0) { "History page offset must not be negative" }
        return observeHistoryItems().map { history ->
            val matching = history
                .filter(::isVisibleHistoryItem)
                .filter { nameQuery.isBlank() || it.name.contains(nameQuery.trim(), ignoreCase = true) }
                .sortedWith(compareByDescending<ExerciseHistoryItem> { it.startedAt }.thenBy { it.id })
            val page = matching.drop(offset)
            ExerciseHistoryPage(page.take(limit), page.size > limit)
        }
    }

    /** Liczniki całej widocznej historii; [weekStartedAtEpochMs] to początek bieżącego tygodnia w strefie UI. */
    fun observeHistoryCounts(weekStartedAtEpochMs: Long): Flow<ExerciseHistoryCounts> =
        observeHistoryItems().map { history ->
            val visible = history.filter(::isVisibleHistoryItem)
            ExerciseHistoryCounts(
                total = visible.size,
                thisWeek = visible.count { it.startedAt.toEpochMilliseconds() >= weekStartedAtEpochMs },
            )
        }

    /**
     * Zapisuje tylko wynik ćwiczenia (korekty po treningu), bez przepisywania surowych próbek w DATA.
     *
     * Domyślna implementacja działa przez [upsert] (który przepisuje też DATA – wolno przy dużych próbkach).
     * Implementacja może nadpisać tę metodę jednym zapytaniem UPDATE samej kolumny wyniku, bez przepisywania próbek.
     * Działa także dla ćwiczeń z usuniętego szablonu (korekta w Historii).
     * @throws IllegalArgumentException gdy ćwiczenie nie istnieje
     */
    suspend fun updateResult(exerciseId: String, result: ExerciseResult) {
        val exercise = requireNotNull(getById(exerciseId)) { "Exercise does not exist" }
        upsert(exercise.copy(result = result, updatedAt = kotlin.time.Clock.System.now()))
    }

    /**
     * Deletes an exercise by its id (together with its DATA record).
     * Also works for exercises whose template has been deleted.
     * @throws IllegalArgumentException if the exercise does not exist
     */
    suspend fun deleteById(id: String)
}

private fun isVisibleHistoryItem(item: ExerciseHistoryItem): Boolean =
    item.result?.sets?.isNotEmpty() == true || item.status == Exercise.Status.FINISHED
