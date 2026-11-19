package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.common.Page
import kotlinx.coroutines.flow.Flow

interface IExerciseTemplateRepository {

    /**
     * Upserts an exercise template and its required devices atomically.
     * @throws IllegalArgumentException if [entity.createdAt] > [entity.updatedAt]
     * @throw IllegalArgumentException if [entity.requiredDevices] contains device which does not exist
     * @throws IllegalArgumentException if [entity.userId] differ from the signed-in user id
     */
    suspend fun upsert(entity: ExerciseTemplate)

    /**
     * @return exercise template by its id, or null when does not exist
     */
    suspend fun getById(id: String): ExerciseTemplate?

    /**
     * @return available templates by its ids, duplicates are omitted and missing are skipped
     */
    suspend fun get(ids: List<String>): List<ExerciseTemplate>

    /**
     * @return all available templates (owned and shared)
     */
    suspend fun getAvailable(): List<ExerciseTemplate>

    /**
     * Gets a filtered page of shared and current-user templates with all their required active devices.
     * Orders according to [filter], then template id ascending.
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
    ): Page<ExerciseTemplate>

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
     * Orders according to [filter], then template id ascending; signed-out users see shared templates.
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
    ): Flow<Page<ExerciseTemplate>>

    /**
     * Deletes an exercise template by its id.
     * @throws IllegalArgumentException if the exercise template does not exist
     */
    suspend fun deleteById(id: String)

}
