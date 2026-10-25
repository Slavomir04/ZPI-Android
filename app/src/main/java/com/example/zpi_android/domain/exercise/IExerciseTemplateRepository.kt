package com.example.zpi_android.domain.exercise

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
     * Deletes an exercise template by its id.
     * @throws IllegalArgumentException if the exercise template does not exist
     */
    suspend fun deleteById(id: String)

}
