package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.pagination.Page
import kotlinx.coroutines.flow.Flow

/**
 * Szablony ćwiczeń.
 *
 * Usuwanie jest **miękkie** (kolumna EXERCISE_TEMPLATE.deleted_at, [ExerciseTemplate.deletedAt]): usunięty szablon
 * znika ze wszystkich metod tego repozytorium, ale treningi wykonane na jego podstawie zostają w historii
 * ([IExerciseRepository] nadal je zwraca, razem z usuniętym szablonem).
 */
interface IExerciseTemplateRepository {

    /**
     * Upserts an exercise template and its required devices atomically.
     * Every required device must exist and be active.
     * Only the signed-in owner's templates can be saved. Copying a shared template requires a new id;
     * changing userId on an existing shared template does not transfer its ownership.
     * A soft-deleted template cannot be saved again (it is no longer available).
     * @throws IllegalArgumentException if [entity.createdAt] > [entity.updatedAt]
     * @throws IllegalArgumentException if the template with this id has been deleted
     */
    suspend fun upsert(entity: ExerciseTemplate)

    /**
     * Gets a snapshot of an available exercise template with its required active devices by its id.
     * @return null if the exercise template does not exist or has been deleted
     */
    suspend fun getById(id: String): ExerciseTemplate?

    /**
     * Gets a snapshot of shared and current-user templates with their required active devices.
     * Deleted templates are not included.
     */
    suspend fun getAvailable(): List<ExerciseTemplate>

    /**
     * Gets a filtered page of shared and current-user templates with all their required active devices.
     */
    suspend fun search(
        filter: ExerciseTemplateFilter = ExerciseTemplateFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Page<List<ExerciseTemplate>>

    /**
     * Emits the current available template and subsequent changes, including required active devices.
     * Follows the signed-in user and emits null when the template is unavailable or gets deleted.
     */
    fun observeById(id: String): Flow<ExerciseTemplate?>

    /**
     * Emits shared and current-user templates and subsequent changes, most recently updated first.
     * Follows the signed-in user and includes changes to required active devices.
     * Deleted templates are not included.
     */
    fun observeAvailable(): Flow<List<ExerciseTemplate>>

    /**
     * Emits a filtered page of available templates and subsequent content or matching-total changes.
     */
    fun observeSearch(
        filter: ExerciseTemplateFilter = ExerciseTemplateFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Flow<Page<List<ExerciseTemplate>>>

    /**
     * Miękko usuwa szablon: ustawia [ExerciseTemplate.deletedAt] (i `updatedAt`) na bieżący czas, niczego nie kasuje.
     * - szablon znika z [getById], [getAvailable], [observeById] i [observeAvailable] – nie da się go edytować
     *   ani rozpocząć na nim nowego treningu,
     * - ćwiczenia wykonane na jego podstawie zostają razem z wynikami (result_json) i surowymi próbkami (DATA);
     *   [IExerciseRepository] zwraca je dalej, z [Exercise.exerciseTemplate] o niepustym `deletedAt`,
     * - powiązania z urządzeniami (EXERCISE_TEMPLATE_DEVICE) zostają – historia pokazuje, na jakich modułach trenowano.
     *
     * Only the signed-in owner can delete a template; shared templates cannot be deleted.
     * @throws IllegalArgumentException if the exercise template does not exist, has already been deleted
     *   or is not owned by the signed-in user
     */
    suspend fun deleteById(id: String)

}
