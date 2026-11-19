package com.example.zpi_android.ui.history

import com.example.zpi_android.domain.common.FilterExpression
import com.example.zpi_android.domain.common.FilterExpression.And
import com.example.zpi_android.domain.common.FilterExpression.Or
import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.common.PageRequest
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
        exercises.observeSearch(historyFilter(nameQuery), PageRequest(limit = limit, offset = offset))

    fun observeCounts(weekStartedAtEpochMs: Long): Flow<ExerciseHistoryCounts> {
        val all = historyFilter(nameQuery = "")
        val thisWeek = all.copy(
            where = And(
                all.where,
                ExerciseFilter.StartedAt(from = Instant.fromEpochMilliseconds(weekStartedAtEpochMs)),
            ),
        )
        val firstItem = PageRequest(limit = 1)
        return combine(
            exercises.observeSearch(all, firstItem),
            exercises.observeSearch(thisWeek, firstItem),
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

    private fun historyFilter(nameQuery: String): ExerciseFilter {
        val conditions = buildList<FilterExpression<ExerciseFilter.Condition>> {
            add(
                Or(
                    ExerciseFilter.Status(Exercise.Status.FINISHED),
                    And(ExerciseFilter.Status(Exercise.Status.IN_PROGRESS), ExerciseFilter.CountedSets(min = 1)),
                ),
            )
            val name = nameQuery.trim()
            if (name.isNotEmpty()) {
                val pattern = "%${name.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")}%"
                add(ExerciseFilter.NameLike(pattern))
            }
        }
        return ExerciseFilter(where = And(conditions))
    }
}
