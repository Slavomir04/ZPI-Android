package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.common.Page
import kotlinx.coroutines.flow.Flow

interface IExerciseRepository {

    /**
     * Upserts an exercise, preserving its existing DATA record.
     * Requires an existing exercise template owned by the signed-in user.
     * Upsert writes the whole [Exercise.result] to EXERCISE.result as JSON, replacing any previous value.
     * Updates [Exercise.countedSets] to the number of result sets, or zero for a null result.
     * @return the saved exercise id, generated when [Exercise.id] is null
     * @throws IllegalArgumentException if [exercise.createdAt] > [exercise.updatedAt]
     * or [exercise.endedAt] precedes [exercise.startedAt]
     * @throws IllegalArgumentException if [exercise.templateId] is not present in the database
     */
    suspend fun upsert(exercise: Exercise): String

    /**
     * Replaces the result and its counted set count for the signed-in user's exercise by its id.
     * @throws IllegalArgumentException if the exercise does not exist or belongs to another user
     * @throws IllegalArgumentException if the exercise or its template is deleted
     */
    suspend fun updateResult(exerciseId: String, result: ExerciseResult?)

    /**
     * Gets exercise by its id.
     * @return null if the exercise does not exist
     */
    suspend fun getById(id: String): Exercise?

    /** Returns accessible exercises in input order, omitting duplicate, ski. */
    suspend fun get(ids: List<String>): List<Exercise>

    /**
     * Gets a snapshot of all exercises owned by the signed-in user, newest first.
     * @return empty list if the user has no exercises
     */
    suspend fun getAll(): List<Exercise>

    /**
     * Gets a filtered page of exercises. Templates and DATA are retrieved separately.
     * Orders according to [filter], then exercise id ascending to keep pagination deterministic.
     * @param filter conditions combined with AND; an empty filter accepts every exercise
     * @param limit maximum number of exercises to return; must be positive
     * @param offset number of matching exercises to skip; must be non-negative
     * @return exercises and pagination metadata for all matches; items are empty when the page is unavailable
     * Total counts are zero when signed out or no exercises match; an excessive offset preserves total counts.
     * @throws IllegalArgumentException if pagination, set-count bounds or date ranges are invalid
     */
    suspend fun search(
        filter: ExerciseFilter = ExerciseFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Page<Exercise>

    /**
     * Emits the current exercise and subsequent changes, including its result.
     * Follows the signed-in user and emits null when signed out or the exercise is unavailable.
     */
    fun observeById(id: String): Flow<Exercise?>

    /**
     * Emits the current user's exercises and subsequent changes, newest first.
     * Includes result changes; emits an empty list when signed out.
     */
    fun observeAll(): Flow<List<Exercise>>

    /**
     * Emits a filtered page and subsequent changes to exercises and results.
     * Follows the signed-in user and recomputes the page as matching exercises are inserted, updated or deleted.
     * Orders according to [filter], then exercise id ascending.
     * @param filter conditions combined with AND; an empty filter accepts every exercise
     * @param limit maximum number of exercises per emission; must be positive
     * @param offset number of matching exercises to skip; must be non-negative
     * @return pages with matching totals; also emits when only the totals change outside the visible page
     * Emits an empty page with zero totals when signed out; an excessive offset preserves matching totals.
     * @throws IllegalArgumentException immediately if pagination, set-count bounds or date ranges are invalid
     */
    fun observeSearch(
        filter: ExerciseFilter = ExerciseFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Flow<Page<Exercise>>

    /**
     * Deletes an exercise by its id.
     * @throws IllegalArgumentException if the exercise does not exist
     */
    suspend fun deleteById(id: String)
}
