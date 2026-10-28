package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.pagination.Page
import kotlinx.coroutines.flow.Flow

interface IExerciseTemplateRepository {

    /**
     * Upserts an exercise template and its required devices atomically.
     * Every required device must exist and be active.
     * Only the signed-in owner's templates can be saved. Copying a shared template requires a new id;
     * changing userId on an existing shared template does not transfer its ownership.
     * @throws IllegalArgumentException if [entity.createdAt] > [entity.updatedAt]
     */
    suspend fun upsert(entity: ExerciseTemplate)

    /**
     * Gets a snapshot of an available exercise template with its required active devices by its id.
     * @return null if the exercise template does not exist
     */
    suspend fun getById(id: String): ExerciseTemplate?

    /**
     * Gets a snapshot of shared and current-user templates with their required active devices.
     */
    suspend fun getAvailable(): List<ExerciseTemplate>

    /**
     * Gets a filtered page of shared and current-user templates with all their required active devices.
     * Orders by update time descending, then template id ascending; signed-out users see shared templates.
     * @param filter conditions combined with AND; required devices must be a subset of availableDeviceIds when set
     * @param limit maximum number of templates to return; must be positive
     * @param offset number of matching templates to skip; must be non-negative
     * @return templates and pagination metadata for all matches, preserving totals for empty pages beyond the end
     * @throws IllegalArgumentException if limit is not positive or offset is negative
     */
    suspend fun search(
        filter: ExerciseTemplateFilter = ExerciseTemplateFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Page<List<ExerciseTemplate>>

    /**
     * Emits the current available template and subsequent changes, including required active devices.
     * Follows the signed-in user and emits null when the template is unavailable.
     */
    fun observeById(id: String): Flow<ExerciseTemplate?>

    /**
     * Emits shared and current-user templates and subsequent changes, most recently updated first.
     * Follows the signed-in user and includes changes to required active devices.
     */
    fun observeAvailable(): Flow<List<ExerciseTemplate>>

    /**
     * Emits a filtered page of available templates and subsequent content or matching-total changes.
     * Follows the signed-in user and includes template changes, required-device links and active-device changes.
     * Orders by update time descending, then template id ascending; signed-out users see shared templates.
     * @param filter conditions combined with AND; required devices must be a subset of availableDeviceIds when set
     * @param limit maximum number of templates per emission; must be positive
     * @param offset number of matching templates to skip; must be non-negative
     * @return pages with matching totals, including when the visible items are unchanged or empty
     * @throws IllegalArgumentException immediately if limit is not positive or offset is negative
     */
    fun observeSearch(
        filter: ExerciseTemplateFilter = ExerciseTemplateFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Flow<Page<List<ExerciseTemplate>>>

    /**
     * Deletes an exercise template by its id.
     * @throws IllegalArgumentException if the exercise template does not exist
     */
    suspend fun deleteById(id: String)

}
