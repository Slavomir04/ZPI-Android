package com.example.zpi_android.ui.history

import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.IExerciseRepository
import javax.inject.Inject
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

data class ExerciseHistoryCounts(val total: Int, val thisWeek: Int)

val Exercise.startedAtEpochMs: Long get() = startedAt.toEpochMilliseconds()
val Exercise.isSimulated: Boolean get() = result?.simulated == true

fun Exercise.isVisibleInHistory(): Boolean = countedSets > 0

class ExerciseHistory @Inject constructor(
    private val exercises: IExerciseRepository,
) {

    fun observePage(limit: Int, offset: Int = 0, nameQuery: String): Flow<Page<Exercise>> =
        exercises.observeSearch(historyFilter(nameQuery), limit, offset)

    fun observeCounts(weekStartedAtEpochMs: Long): Flow<ExerciseHistoryCounts> {
        val all = historyFilter(nameQuery = "")
        val thisWeek = all.copy(startedFrom = Instant.fromEpochMilliseconds(weekStartedAtEpochMs))
        return combine(
            exercises.observeSearch(all, limit = 1),
            exercises.observeSearch(thisWeek, limit = 1),
        ) { allPage, weekPage ->
            ExerciseHistoryCounts(total = allPage.totalItems.toInt(), thisWeek = weekPage.totalItems.toInt())
        }
    }

    fun observeAll(): Flow<List<Exercise>> =
        exercises.observeAll().map { all -> all.filter { it.isVisibleInHistory() } }

    fun observe(exerciseId: String): Flow<Exercise?> = exercises.observeById(exerciseId)

    suspend fun updateResult(exerciseId: String, result: ExerciseResult) {
        exercises.updateResult(exerciseId, result)
    }

    private fun historyFilter(nameQuery: String) = ExerciseFilter(
        nameContains = nameQuery.trim().takeIf { it.isNotEmpty() }?.let { name ->
            "%${name.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")}%"
        },
        statuses = setOf(Exercise.Status.FINISHED, Exercise.Status.IN_PROGRESS),
        minCountedSets = 1,
    )
}
