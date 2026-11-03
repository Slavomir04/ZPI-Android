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
     * Lekka wersja [observeAll] na potrzeby list (szablony, Historia, Statystyki): ćwiczenia **bez**
     * surowych próbek ([Exercise.data] = null). Surowe próbki to megabajty na trening – listy ich nie potrzebują.
     *
     * Domyślna implementacja tylko odrzuca dane po wczytaniu (nie oszczędza pamięci).
     * Implementacja może nadpisać tę metodę zapytaniem bez JOIN-a do DATA.
     */
    fun observeHistory(): Flow<List<Exercise>> = observeAll().map { exercises -> exercises.map { it.copy(data = null) } }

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
