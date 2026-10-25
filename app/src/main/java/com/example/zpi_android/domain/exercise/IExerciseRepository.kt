package com.example.zpi_android.domain.exercise

import kotlinx.coroutines.flow.Flow

interface IExerciseRepository {

    /**
     * Upserts an exercise and its optional DATA record atomically.
     * Requires an existing exercise template owned by the signed-in user.
     * Shared templates must first be saved as an owned copy with a new id.
     * Ownership is checked against the stored template, not the object passed by the caller.
     * A null [Exercise.data] removes the DATA record; a non-null value with empty samples is saved.
     * @return the saved exercise id, generated when [Exercise.id] is null
     * @throws IllegalArgumentException if [exercise.createdAt] > [exercise.updatedAt]
     * @throws IllegalArgumentException if [exercise.exerciseTemplate.id] is not present in the database
     */
    suspend fun upsert(exercise: Exercise): String

    /**
     * Gets a snapshot of an exercise owned by the signed-in user by its id.
     * @return null if the exercise does not exist
     */
    suspend fun getById(id: String): Exercise?

    /**
     * Gets a snapshot of all exercises owned by the signed-in user, newest first.
     * @return empty list if the user has no exercises
     */
    suspend fun getAll(): List<Exercise>

    /**
     * Emits the current exercise and subsequent changes, including its template, devices and data.
     * Follows the signed-in user and emits null when signed out or the exercise is unavailable.
     */
    fun observeById(id: String): Flow<Exercise?>

    /**
     * Emits the current user's exercises and subsequent changes, newest first.
     * Includes changes to their templates, devices and data; emits an empty list when signed out.
     */
    fun observeAll(): Flow<List<Exercise>>

    /**
     * Deletes an exercise by its id.
     * @throws IllegalArgumentException if the exercise does not exist
     */
    suspend fun deleteById(id: String)
}
