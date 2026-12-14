package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.common.PageRequest
import kotlinx.coroutines.flow.Flow

interface IExerciseTemplateRepository {

    /**
     * Upserts an exercise template and its required devices atomically.
     * @throws IllegalArgumentException if `entity.createdAt` > `entity.updatedAt`
     * @throws IllegalArgumentException if `entity.requiredDevices` contains a missing or soft-deleted device
     * @throws IllegalArgumentException if `entity.userId` differs from the signed-in user id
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
     */
    suspend fun search(
        filter: ExerciseTemplateFilter = ExerciseTemplateFilter(),
        pageRequest: PageRequest = PageRequest(),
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
     * Signed-out users see shared templates.
     */
    fun observeSearch(
        filter: ExerciseTemplateFilter = ExerciseTemplateFilter(),
        pageRequest: PageRequest = PageRequest(),
    ): Flow<Page<ExerciseTemplate>>

    /**
     * Deletes an exercise template by its id.
     * @throws IllegalArgumentException if the exercise template does not exist
     */
    suspend fun deleteById(id: String)

}
