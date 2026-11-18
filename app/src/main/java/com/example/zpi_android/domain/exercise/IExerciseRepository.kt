package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.pagination.Page
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

interface IExerciseRepository {

    /**
     * Upserts an exercise and its optional DATA record atomically.
     * Requires an existing exercise template owned by the signed-in user.
     * Shared templates must first be saved as an owned copy with a new id.
     * Ownership is checked against the stored template, not the object passed by the caller.
     * A null [Exercise.data] removes the DATA record; a non-null value with empty samples is saved.
     * Upsert writes the whole [Exercise.result] to EXERCISE.result as JSON, replacing any previous value.
     * Result changes are committed atomically with the exercise and its DATA record.
     * @return the saved exercise id, generated when [Exercise.id] is null
     * @throws IllegalArgumentException if [exercise.createdAt] > [exercise.updatedAt]
     * @throws IllegalArgumentException if [exercise.exerciseTemplate.id] is not present in the database
     */
    suspend fun upsert(exercise: Exercise): String

    /**
     * Replaces only the result of the signed-in user's exercise and refreshes its update time.
     * Other exercise fields and its DATA record are left unchanged.
     * @throws IllegalArgumentException if the exercise does not exist or belongs to another user
     * @throws IllegalArgumentException if the exercise or its template is deleted
     */
    suspend fun updateResult(exerciseId: String, result: ExerciseResult?)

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
     * Gets a filtered page of the signed-in user's exercises with complete templates, devices, results and data.
     * Orders by start time descending, then exercise id ascending to keep pagination deterministic.
     * @param filter conditions combined with AND; an empty filter accepts every exercise
     * @param limit maximum number of exercises to return; must be positive
     * @param offset number of matching exercises to skip; must be non-negative
     * @return exercises and pagination metadata for all matches; items are empty when the page is unavailable
     * Total counts are zero when signed out or no exercises match; an excessive offset preserves total counts.
     * @throws IllegalArgumentException if pagination is invalid or createdFrom is later than createdBefore
     */
    suspend fun search(
        filter: ExerciseFilter = ExerciseFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Page<List<Exercise>>

    /**
     * Emits the current exercise and subsequent changes, including its result, template, devices and data.
     * Follows the signed-in user and emits null when signed out or the exercise is unavailable.
     */
    fun observeById(id: String): Flow<Exercise?>

    /**
     * Emits the current user's exercises and subsequent changes, newest first.
     * Includes changes to their results, templates, devices and data; emits an empty list when signed out.
     */
    fun observeAll(): Flow<List<Exercise>>

    /**
     * Emits a filtered page and subsequent changes to its exercises, results, templates, devices and data.
     * Follows the signed-in user and recomputes the page as matching exercises are inserted, updated or deleted.
     * Orders by start time descending, then exercise id ascending.
     * @param filter conditions combined with AND; an empty filter accepts every exercise
     * @param limit maximum number of exercises per emission; must be positive
     * @param offset number of matching exercises to skip; must be non-negative
     * @return pages with matching totals; also emits when only the totals change outside the visible page
     * Emits an empty page with zero totals when signed out; an excessive offset preserves matching totals.
     * @throws IllegalArgumentException immediately if pagination is invalid or createdFrom is later than createdBefore
     */
    fun observeSearch(
        filter: ExerciseFilter = ExerciseFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Flow<Page<List<Exercise>>>

    /**
     * Emits the signed-in user's history and subsequent changes, newest first.
     * History holds finished and in-progress exercises with at least one recorded set,
     * and finished exercises without a result.
     * Reads only exercise rows: template steps, devices and DATA records are not loaded.
     * Emits an empty list when signed out.
     */
    fun observeHistoryItems(): Flow<List<ExerciseHistoryItem>>

    /**
     * Emits a page of history items whose name contains [nameQuery], and subsequent changes.
     * Name matching ignores letter case and Polish diacritics; a blank query accepts every item.
     * Orders by start time descending, then exercise id ascending.
     * @param limit maximum number of items per emission; must be positive
     * @param offset number of matching items to skip; must be non-negative
     * @return items and whether more items match after them; an empty page when signed out
     * @throws IllegalArgumentException immediately if pagination is invalid
     */
    fun observeHistoryPage(
        limit: Int,
        offset: Int = 0,
        nameQuery: String = "",
    ): Flow<ExerciseHistoryPage>

    /**
     * Emits the number of all history items and of those started at or after [weekStartedAt].
     * Emits zero counts when signed out.
     */
    fun observeHistoryCounts(weekStartedAt: Instant): Flow<ExerciseHistoryCounts>

    /**
     * Deletes an exercise by its id.
     * @throws IllegalArgumentException if the exercise does not exist
     */
    suspend fun deleteById(id: String)
}
