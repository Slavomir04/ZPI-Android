package com.example.zpi_android.data.powersync.exercise.queries

import com.example.zpi_android.data.powersync.entity.ExerciseEntity
import com.example.zpi_android.data.powersync.entity.ExerciseEntity.Companion.toExerciseEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateEntity
import com.example.zpi_android.data.powersync.exercise.toDomain
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.common.Page
import com.powersync.db.Queries
import com.powersync.db.SqlCursor
import com.powersync.db.getLong
import com.powersync.db.getStringOptional
import com.powersync.db.internal.ConnectionContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal object ExerciseQueries {
    private const val ID_BATCH_SIZE = 900

    fun findEntityById(context: ConnectionContext, id: String): ExerciseEntity? = context.getOptional(
        "SELECT * FROM ${ExerciseEntity.tableName} WHERE id = ?",
        listOf(id),
    ) { it.toExerciseEntity() }

    suspend fun findById(
        queries: Queries,
        id: String,
        userId: String,
    ): Exercise? = queries.getAll(
        SELECT_BY_ID,
        listOf(id, userId),
        mapper = ::toExercise,
    ).firstOrNull()

    suspend fun findByIds(queries: Queries, ids: List<String>, userId: String): List<Exercise> =
        ids.distinct().chunked(ID_BATCH_SIZE).flatMap { batch ->
            val exercises = queries.getAll(
                "$SELECT_EXERCISES WHERE $ACCESSIBLE AND exercise.id IN (${batch.joinToString { "?" }})",
                listOf(userId) + batch,
                mapper = ::toExercise,
            ).associateBy { it.id }
            batch.mapNotNull(exercises::get)
        }

    suspend fun findAll(
        queries: Queries,
        userId: String,
    ): List<Exercise> = queries.getAll(
        SELECT_ALL,
        listOf(userId),
        mapper = ::toExercise,
    )

    fun observeById(
        queries: Queries,
        id: String,
        userId: String,
    ): Flow<Exercise?> = queries.watch(SELECT_BY_ID, listOf(id, userId), mapper = ::toExercise)
        .map { it.firstOrNull() }

    fun observeAll(
        queries: Queries,
        userId: String,
    ): Flow<List<Exercise>> = queries.watch(SELECT_ALL, listOf(userId), mapper = ::toExercise)

    suspend fun search(
        queries: Queries,
        userId: String,
        filter: ExerciseFilter,
        limit: Int,
        offset: Int,
    ): Page<Exercise> {
        val query = searchQuery(userId, filter, limit, offset)
        return queries.getAll(query.sql, query.parameters, mapper = ::toSearchRow)
            .toPage(limit, offset)
    }

    fun observeSearch(
        queries: Queries,
        userId: String,
        filter: ExerciseFilter,
        limit: Int,
        offset: Int,
    ): Flow<Page<Exercise>> {
        val query = searchQuery(userId, filter, limit, offset)
        return queries.watch(query.sql, query.parameters, mapper = ::toSearchRow).map { it.toPage(limit, offset) }
    }

    private fun searchQuery(userId: String, filter: ExerciseFilter, limit: Int, offset: Int): SearchQuery {
        val conditions = mutableListOf(ACCESSIBLE)
        val parameters = mutableListOf<Any?>(userId)
        filter.nameContains?.let { name ->
            conditions += "$NORMALIZED_NAME LIKE $NORMALIZED_NAME_PATTERN ESCAPE '\\'"
            parameters += name
        }
        if (filter.statuses.isNotEmpty()) {
            conditions += "exercise.status IN (${filter.statuses.joinToString { "?" }})"
            parameters.addAll(filter.statuses.map { it.name })
        }
        filter.templateId?.let { templateId ->
            conditions += "exercise.template_id = ?"
            parameters += templateId
        }
        filter.createdFrom?.let { createdFrom ->
            conditions += "exercise.created_at >= ?"
            parameters += createdFrom.toEpochMilliseconds()
        }
        filter.createdBefore?.let { createdBefore ->
            conditions += "exercise.created_at < ?"
            parameters += createdBefore.toEpochMilliseconds()
        }
        filter.startedFrom?.let { startedFrom ->
            conditions += "exercise.started_at >= ?"
            parameters += startedFrom.toEpochMilliseconds()
        }
        filter.startedBefore?.let { startedBefore ->
            conditions += "exercise.started_at < ?"
            parameters += startedBefore.toEpochMilliseconds()
        }
        filter.endedFrom?.let { endedFrom ->
            conditions += "exercise.ended_at >= ?"
            parameters += endedFrom.toEpochMilliseconds()
        }
        filter.endedBefore?.let { endedBefore ->
            conditions += "exercise.ended_at < ?"
            parameters += endedBefore.toEpochMilliseconds()
        }
        filter.minCountedSets?.let { minimum ->
            conditions += "exercise.counted_sets >= ?"
            parameters += minimum
        }
        filter.maxCountedSets?.let { maximum ->
            conditions += "exercise.counted_sets <= ?"
            parameters += maximum
        }
        parameters += limit
        parameters += offset
        val sortColumn = when (filter.sortBy) {
            ExerciseFilter.SortBy.NAME -> "name_snapshot"
            ExerciseFilter.SortBy.STATUS -> "status"
            ExerciseFilter.SortBy.TEMPLATE_ID -> "template_id"
            ExerciseFilter.SortBy.CREATED_AT -> "created_at"
            ExerciseFilter.SortBy.UPDATED_AT -> "updated_at"
            ExerciseFilter.SortBy.STARTED_AT -> "started_at"
            ExerciseFilter.SortBy.ENDED_AT -> "ended_at"
            ExerciseFilter.SortBy.COUNTED_SETS -> "counted_sets"
        }
        val direction = if (filter.sortAscending) "ASC" else "DESC"
        return SearchQuery(
            sql = """
                WITH matching_exercises AS (
                    SELECT exercise.id, exercise.$sortColumn
                    FROM ${ExerciseEntity.tableName} AS exercise
                    INNER JOIN ${ExerciseTemplateEntity.tableName} AS template ON template.id = exercise.template_id
                    WHERE ${conditions.joinToString(" AND ")}
                ), page_exercises AS (
                    SELECT id FROM matching_exercises
                    ORDER BY $sortColumn $direction, id
                    LIMIT ? OFFSET ?
                ), exercise_rows AS (
                    $SELECT_EXERCISES
                    WHERE exercise.id IN (SELECT id FROM page_exercises)
                )
                SELECT exercise_rows.*, totals.total_items
                FROM (SELECT COUNT(*) AS total_items FROM matching_exercises) AS totals
                LEFT JOIN exercise_rows ON 1 = 1
                ORDER BY exercise_rows.$sortColumn $direction, exercise_rows.id
            """.trimIndent(),
            parameters = parameters,
        )
    }

    private data class SearchQuery(val sql: String, val parameters: List<Any?>)

    private data class SearchRow(val exercise: Exercise?, val totalItems: Long)

    private fun toSearchRow(cursor: SqlCursor): SearchRow = SearchRow(
        exercise = cursor.getStringOptional("id")?.let { toExercise(cursor) },
        totalItems = cursor.getLong("total_items"),
    )

    private fun List<SearchRow>.toPage(limit: Int, offset: Int): Page<Exercise> = Page(
        items = mapNotNull { it.exercise },
        limit = limit,
        offset = offset,
        totalItems = first().totalItems,
    )

    fun insert(context: ConnectionContext, entity: ExerciseEntity) {
        context.execute(
            """
                INSERT INTO ${ExerciseEntity.tableName}
                    (id, user_id, template_id, name_snapshot, description, result, counted_sets, started_at, ended_at,
                        status, created_at, updated_at, deleted_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            listOf(
                entity.id, entity.userId, entity.templateId, entity.nameSnapshot, entity.description, entity.result,
                entity.countedSets, entity.startedAt, entity.endedAt, entity.status, entity.createdAt, entity.updatedAt, entity.deletedAt,
            ),
        )
    }

    fun update(context: ConnectionContext, entity: ExerciseEntity) {
        context.execute(
            """
                UPDATE ${ExerciseEntity.tableName}
                SET template_id = ?, name_snapshot = ?, description = ?, result = ?, counted_sets = ?, status = ?, started_at = ?, ended_at = ?, created_at = ?, updated_at = ?
                WHERE id = ?
            """.trimIndent(),
            listOf(
                entity.templateId, entity.nameSnapshot, entity.description, entity.result, entity.countedSets, entity.status, entity.startedAt, entity.endedAt,
                entity.createdAt, entity.updatedAt, entity.id,
            ),
        )
    }

    fun updateResult(context: ConnectionContext, id: String, result: String?, countedSets: Int, updatedAt: Long) {
        context.execute(
            "UPDATE ${ExerciseEntity.tableName} SET result = ?, counted_sets = ?, updated_at = ? WHERE id = ?",
            listOf(result, countedSets, updatedAt, id),
        )
    }

    fun deleteById(context: ConnectionContext, id: String) {
        context.execute("DELETE FROM ${ExerciseEntity.tableName} WHERE id = ?", listOf(id))
    }

    private fun toExercise(cursor: SqlCursor): Exercise = cursor.toExerciseEntity().toDomain()

    private const val ACCESSIBLE = """
        exercise.deleted_at IS NULL AND template.deleted_at IS NULL
        AND exercise.user_id = ? AND template.user_id = exercise.user_id
    """

    private val SELECT_EXERCISES = """
        SELECT exercise.*
        FROM ${ExerciseEntity.tableName} AS exercise
        INNER JOIN ${ExerciseTemplateEntity.tableName} AS template ON template.id = exercise.template_id
    """.trimIndent()

    private val SELECT_BY_ID = "$SELECT_EXERCISES WHERE exercise.id = ? AND $ACCESSIBLE"
    private val SELECT_ALL =
        "$SELECT_EXERCISES WHERE $ACCESSIBLE ORDER BY exercise.started_at DESC, exercise.id"

    private val POLISH_LETTERS = listOf(
        "ą" to "a", "Ą" to "a", "ć" to "c", "Ć" to "c", "ę" to "e", "Ę" to "e",
        "ł" to "l", "Ł" to "l", "ń" to "n", "Ń" to "n", "ó" to "o", "Ó" to "o",
        "ś" to "s", "Ś" to "s", "ź" to "z", "Ź" to "z", "ż" to "z", "Ż" to "z",
    )

    private fun normalizedNameSql(value: String): String = POLISH_LETTERS.fold(value) { expression, (source, target) ->
        "replace($expression, '$source', '$target')"
    }.let { "lower($it)" }

    private val NORMALIZED_NAME = normalizedNameSql("exercise.name_snapshot")
    private val NORMALIZED_NAME_PATTERN = normalizedNameSql("?")
}
