package com.example.zpi_android.ui.history

import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.IExerciseRepository
import javax.inject.Inject
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

data class HistoryEntry(
    val exerciseId: String,
    val name: String,
    val templateId: String,
    val startedAtEpochMs: Long,
    val status: Exercise.Status,
    val templateDeleted: Boolean = false,
    val result: ExerciseResult?,
) {
    val isSimulated: Boolean get() = result?.simulated == true
}

data class HistoryEntriesPage(
    val entries: List<HistoryEntry>,
    val hasMore: Boolean,
)

data class ExerciseHistoryCounts(val total: Int, val thisWeek: Int)

fun HistoryEntry.isVisibleInHistory(): Boolean {
    val result = result ?: return status == Exercise.Status.FINISHED
    return result.sets.isNotEmpty()
}

// Historia na IExerciseRepository z main: strony z observeSearch, liczniki z totalItems.
@OptIn(ExperimentalTime::class)
class ExerciseHistory @Inject constructor(
    private val exercises: IExerciseRepository,
) {

    fun observePage(limit: Int, offset: Int = 0, nameQuery: String): Flow<HistoryEntriesPage> =
        exercises.observeSearch(historyFilter(nameQuery), limit, offset).map { page ->
            HistoryEntriesPage(
                entries = page.items.mapNotNull { it.toEntry() }.filter { it.isVisibleInHistory() },
                hasMore = page.hasNext,
            )
        }

    fun observeCounts(weekStartedAtEpochMs: Long): Flow<ExerciseHistoryCounts> {
        val all = historyFilter(nameQuery = "")
        val thisWeek = all.copy(createdFrom = Instant.fromEpochMilliseconds(weekStartedAtEpochMs))
        return combine(
            exercises.observeSearch(all, limit = 1),
            exercises.observeSearch(thisWeek, limit = 1),
        ) { allPage, weekPage ->
            ExerciseHistoryCounts(total = allPage.totalItems.toInt(), thisWeek = weekPage.totalItems.toInt())
        }
    }

    fun observeAll(): Flow<List<HistoryEntry>> =
        exercises.observeAll().map { all -> all.mapNotNull { it.toEntry() }.filter { it.isVisibleInHistory() } }

    fun observe(exerciseId: String): Flow<HistoryEntry?> =
        exercises.observeById(exerciseId).map { it?.toEntry() }

    suspend fun updateResult(exerciseId: String, result: ExerciseResult) {
        val exercise = requireNotNull(exercises.getById(exerciseId)) { "Ćwiczenie nie istnieje" }
        exercises.upsert(exercise.copy(result = result, updatedAt = Clock.System.now()))
    }

    private fun historyFilter(nameQuery: String) = ExerciseFilter(
        nameContains = nameQuery.trim().ifEmpty { null },
        statuses = setOf(Exercise.Status.FINISHED, Exercise.Status.IN_PROGRESS),
    )

    private fun Exercise.toEntry(): HistoryEntry? {
        val id = id ?: return null
        return HistoryEntry(
            exerciseId = id,
            name = name,
            templateId = exerciseTemplate.id,
            startedAtEpochMs = result?.startedAtEpochMs ?: createdAt.toEpochMilliseconds(),
            status = status,
            templateDeleted = exerciseTemplate.deletedAt != null,
            result = result,
        )
    }
}
