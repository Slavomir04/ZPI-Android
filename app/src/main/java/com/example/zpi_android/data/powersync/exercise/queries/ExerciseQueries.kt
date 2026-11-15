package com.example.zpi_android.data.powersync.exercise.queries

import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.entity.DeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseEntity
import com.example.zpi_android.data.powersync.entity.ExerciseEntity.Companion.toExerciseEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateDeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateEntity
import com.example.zpi_android.data.powersync.exercise.joinedDevice
import com.example.zpi_android.data.powersync.exercise.PowerSyncDataCodec
import com.example.zpi_android.data.powersync.exercise.toDomain
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.exercise.ExerciseHistoryCounts
import com.example.zpi_android.domain.exercise.ExerciseHistoryItem
import com.example.zpi_android.domain.exercise.ExerciseHistoryPage
import com.example.zpi_android.domain.pagination.Page
import com.powersync.db.Queries
import com.powersync.db.SqlCursor
import com.powersync.db.getLong
import com.powersync.db.getLongOptional
import com.powersync.db.getString
import com.powersync.db.getStringOptional
import com.powersync.db.internal.ConnectionContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.Normalizer
import kotlin.time.Instant

internal object ExerciseQueries {
    fun findEntityById(context: ConnectionContext, id: String): ExerciseEntity? = context.getOptional(
        "SELECT * FROM ${ExerciseEntity.tableName} WHERE id = ?",
        listOf(id),
    ) { it.toExerciseEntity() }

    suspend fun findById(queries: Queries, id: String, userId: String?): Exercise? = queries.getAll(
        SELECT_BY_ID,
        listOf(id, userId),
        mapper = ::toRow,
    ).toExercises().firstOrNull()

    suspend fun findAll(queries: Queries, userId: String): List<Exercise> = queries.getAll(
        SELECT_ALL,
        listOf(userId),
        mapper = ::toRow,
    ).toExercises()

    fun observeById(queries: Queries, id: String, userId: String): Flow<Exercise?> = queries.watch(
        SELECT_BY_ID,
        listOf(id, userId),
        mapper = ::toRow,
    ).map { it.toExercises().firstOrNull() }

    fun observeAll(queries: Queries, userId: String): Flow<List<Exercise>> = queries.watch(
        SELECT_ALL,
        listOf(userId),
        mapper = ::toRow,
    ).map { it.toExercises() }

    fun observeHistory(queries: Queries, userId: String): Flow<List<ExerciseHistoryItem>> = queries.watch(
        SELECT_HISTORY,
        listOf(userId),
        mapper = ::toHistoryItem,
    )

    fun observeHistoryById(
        queries: Queries,
        id: String,
        userId: String,
    ): Flow<ExerciseHistoryItem?> = queries.watch(
        SELECT_HISTORY_BY_ID,
        listOf(id, userId),
        mapper = ::toHistoryItem,
    ).map { it.firstOrNull() }

    fun observeHistoryPage(
        queries: Queries,
        userId: String,
        limit: Int,
        offset: Int,
        nameQuery: String,
    ): Flow<ExerciseHistoryPage> {
        val query = historyPageQuery(userId, limit, offset, nameQuery)
        return queries.watch(query.sql, query.parameters, mapper = ::toHistoryItem).map { rows ->
            ExerciseHistoryPage(
                items = rows.take(limit),
                hasMore = rows.size > limit,
            )
        }
    }

    fun observeHistoryCounts(
        queries: Queries,
        userId: String,
        weekStartedAtEpochMs: Long,
    ): Flow<ExerciseHistoryCounts> = queries.watch(
        SELECT_HISTORY_COUNTS,
        listOf(weekStartedAtEpochMs, userId),
        mapper = ::toHistoryCounts,
    ).map { rows -> rows.single() }

    suspend fun search(
        queries: Queries,
        userId: String,
        filter: ExerciseFilter,
        limit: Int,
        offset: Int,
    ): Page<List<Exercise>> {
        val query = searchQuery(userId, filter, limit, offset)
        return queries.getAll(query.sql, query.parameters, mapper = ::toSearchRow).toPage(limit, offset)
    }

    fun observeSearch(
        queries: Queries,
        userId: String,
        filter: ExerciseFilter,
        limit: Int,
        offset: Int,
    ): Flow<Page<List<Exercise>>> {
        val query = searchQuery(userId, filter, limit, offset)
        return queries.watch(query.sql, query.parameters, mapper = ::toSearchRow).map { it.toPage(limit, offset) }
    }

    private fun searchQuery(userId: String, filter: ExerciseFilter, limit: Int, offset: Int): SearchQuery {
        val conditions = mutableListOf(ACCESSIBLE)
        val parameters = mutableListOf<Any?>(userId)
        filter.nameContains?.let { name ->
            conditions += "exercise.name_snapshot LIKE ? ESCAPE '\\'"
            parameters += "%${name.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")}%"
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
        parameters += limit
        parameters += offset
        return SearchQuery(
            sql = """
                WITH matching_exercises AS (
                    SELECT exercise.id, exercise.started_at
                    FROM ${ExerciseEntity.tableName} AS exercise
                    INNER JOIN ${ExerciseTemplateEntity.tableName} AS template ON template.id = exercise.template_id
                    WHERE ${conditions.joinToString(" AND ")}
                ), page_exercises AS (
                    SELECT id FROM matching_exercises
                    ORDER BY started_at DESC, id
                    LIMIT ? OFFSET ?
                ), exercise_rows AS (
                    $SELECT_EXERCISES
                    WHERE exercise.id IN (SELECT id FROM page_exercises)
                )
                SELECT exercise_rows.*, totals.total_items
                FROM (SELECT COUNT(*) AS total_items FROM matching_exercises) AS totals
                LEFT JOIN exercise_rows ON 1 = 1
                ORDER BY exercise_rows.started_at DESC, exercise_rows.id, exercise_rows.device_id
            """.trimIndent(),
            parameters = parameters,
        )
    }

    private data class SearchQuery(val sql: String, val parameters: List<Any?>)

    private fun historyPageQuery(userId: String, limit: Int, offset: Int, nameQuery: String): SearchQuery {
        val conditions = mutableListOf(HISTORY_ACCESSIBLE, HISTORY_VISIBLE)
        val parameters = mutableListOf<Any?>(userId)
        val normalizedName = nameQuery.normalizedForHistorySearch()
        if (normalizedName.isNotEmpty()) {
            conditions += "$NORMALIZED_HISTORY_NAME LIKE ? ESCAPE '\\'"
            parameters += "%${normalizedName.escapeLikePattern()}%"
        }
        parameters += limit + 1
        parameters += offset
        return SearchQuery(
            sql = "$SELECT_HISTORY_BASE WHERE ${conditions.joinToString(" AND ")} " +
                "ORDER BY exercise.started_at DESC, exercise.id LIMIT ? OFFSET ?",
            parameters = parameters,
        )
    }

    private data class SearchRow(val exercise: ExerciseRow?, val totalItems: Long)

    private fun toSearchRow(cursor: SqlCursor): SearchRow = SearchRow(
        exercise = cursor.getStringOptional("id")?.let { toRow(cursor) },
        totalItems = cursor.getLong("total_items"),
    )

    private fun List<SearchRow>.toPage(limit: Int, offset: Int): Page<List<Exercise>> = Page(
        items = mapNotNull { it.exercise }.toExercises(),
        limit = limit,
        offset = offset,
        totalItems = first().totalItems,
    )

    fun insert(context: ConnectionContext, entity: ExerciseEntity) {
        context.execute(
            """
                INSERT INTO ${ExerciseEntity.tableName}
                    (id, user_id, template_id, name_snapshot, description, result, started_at, ended_at,
                        status, created_at, updated_at, deleted_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            listOf(
                entity.id, entity.userId, entity.templateId, entity.nameSnapshot, entity.description, entity.result,
                entity.startedAt, entity.endedAt, entity.status, entity.createdAt, entity.updatedAt, entity.deletedAt,
            ),
        )
    }

    fun update(context: ConnectionContext, entity: ExerciseEntity) {
        context.execute(
            """
                UPDATE ${ExerciseEntity.tableName}
                SET template_id = ?, name_snapshot = ?, description = ?, result = ?, status = ?, ended_at = ?, created_at = ?, updated_at = ?
                WHERE id = ?
            """.trimIndent(),
            listOf(
                entity.templateId, entity.nameSnapshot, entity.description, entity.result, entity.status, entity.endedAt,
                entity.createdAt, entity.updatedAt, entity.id,
            ),
        )
    }

    fun updateResult(context: ConnectionContext, id: String, result: String, updatedAt: Long) {
        context.execute(
            "UPDATE ${ExerciseEntity.tableName} SET result = ?, updated_at = ? WHERE id = ?",
            listOf(result, updatedAt, id),
        )
    }

    fun deleteById(context: ConnectionContext, id: String) {
        context.execute("DELETE FROM ${ExerciseEntity.tableName} WHERE id = ?", listOf(id))
    }

    private fun toRow(cursor: SqlCursor): ExerciseRow = with(cursor) {
        ExerciseRow(
            exercise = toExerciseEntity(),
            template = ExerciseTemplateEntity(
                id = getString("template_id"),
                userId = getStringOptional("template_user_id"),
                name = getString("template_name"),
                description = getStringOptional("template_description"),
                minAppVersion = getLongOptional("min_app_version")?.toInt(),
                sequenceJson = getString("sequence_json"),
                createdAt = getLong("template_created_at"),
                updatedAt = getLong("template_updated_at"),
                deletedAt = getLongOptional("template_deleted_at"),
            ),
            data = getStringOptional("data_id")?.let { dataId ->
                DataEntity(
                    id = dataId,
                    exerciseId = getString("id"),
                    imuSamples = getString("imu_samples"),
                    chartSettings = getStringOptional("chart_settings"),
                    createdAt = getLong("data_created_at"),
                    updatedAt = getLong("data_updated_at"),
                )
            },
            device = joinedDevice(),
        )
    }

    private fun toHistoryItem(cursor: SqlCursor): ExerciseHistoryItem = with(cursor) {
        ExerciseHistoryItem(
            id = getString("id"),
            name = getString("name_snapshot"),
            templateId = getString("template_id"),
            startedAt = Instant.fromEpochMilliseconds(getLong("started_at")),
            status = Exercise.Status.valueOf(getString("status")),
            templateDeleted = getLongOptional("template_deleted_at") != null,
            result = historyCodec.jsonToExerciseResult(getStringOptional("result")),
        )
    }

    private fun toHistoryCounts(cursor: SqlCursor): ExerciseHistoryCounts = with(cursor) {
        ExerciseHistoryCounts(
            total = getLong("total_items").toInt(),
            thisWeek = getLong("this_week_items").toInt(),
        )
    }

    private data class ExerciseRow(
        val exercise: ExerciseEntity,
        val template: ExerciseTemplateEntity,
        val data: DataEntity?,
        val device: Device?,
    )

    private fun List<ExerciseRow>.toExercises(): List<Exercise> = groupBy { it.exercise.id }.values.map { rows ->
        val row = rows.first()
        row.exercise.toDomain(
            template = row.template.toDomain(requiredDevices = rows.mapNotNull { it.device }.distinctBy { it.id }),
            data = row.data?.toDomain(),
        )
    }

    private const val ACCESSIBLE = """
        exercise.deleted_at IS NULL
        AND exercise.user_id = ? AND template.user_id = exercise.user_id
    """

    private const val HISTORY_ACCESSIBLE = """
        exercise.deleted_at IS NULL
        AND exercise.user_id = ? AND template.user_id = exercise.user_id
    """

    private const val HISTORY_VISIBLE = """
        (exercise.status = 'FINISHED'
        OR COALESCE(json_array_length(exercise.result, '$.sets'), 0) > 0)
    """

    private val SELECT_EXERCISES = """
        SELECT exercise.*,
            template.user_id AS template_user_id,
            template.name AS template_name, template.description AS template_description,
            template.min_app_version, template.sequence_json,
            template.created_at AS template_created_at, template.updated_at AS template_updated_at,
            template.deleted_at AS template_deleted_at,
            data.id AS data_id, data.imu_samples, data.chart_settings,
            data.created_at AS data_created_at, data.updated_at AS data_updated_at,
            device.id AS device_id, device.name AS device_name, device.firmware_version AS device_firmware_version
        FROM ${ExerciseEntity.tableName} AS exercise
        INNER JOIN ${ExerciseTemplateEntity.tableName} AS template ON template.id = exercise.template_id
        LEFT JOIN ${DataEntity.tableName} AS data ON data.exercise_id = exercise.id
        LEFT JOIN ${ExerciseTemplateDeviceEntity.tableName} AS link ON link.id_exercise_template = template.id
        LEFT JOIN ${DeviceEntity.tableName} AS device ON device.id = link.id_device AND device.deleted_at IS NULL
    """.trimIndent()

    private val SELECT_BY_ID = "$SELECT_EXERCISES WHERE exercise.id = ? AND $ACCESSIBLE ORDER BY device.id"
    private val SELECT_ALL =
        "$SELECT_EXERCISES WHERE $ACCESSIBLE ORDER BY exercise.started_at DESC, exercise.id, device.id"

    private val SELECT_HISTORY_BASE = """
        SELECT exercise.id, exercise.name_snapshot, exercise.template_id, exercise.result,
            exercise.started_at, exercise.status, template.deleted_at AS template_deleted_at
        FROM ${ExerciseEntity.tableName} AS exercise
        INNER JOIN ${ExerciseTemplateEntity.tableName} AS template ON template.id = exercise.template_id
    """.trimIndent()

    private val SELECT_HISTORY =
        "$SELECT_HISTORY_BASE WHERE $HISTORY_ACCESSIBLE ORDER BY exercise.started_at DESC, exercise.id"
    private val SELECT_HISTORY_BY_ID =
        "$SELECT_HISTORY_BASE WHERE exercise.id = ? AND $HISTORY_ACCESSIBLE"

    private val SELECT_HISTORY_COUNTS = """
        SELECT COUNT(*) AS total_items,
            COALESCE(SUM(CASE WHEN exercise.started_at >= ? THEN 1 ELSE 0 END), 0) AS this_week_items
        FROM ${ExerciseEntity.tableName} AS exercise
        INNER JOIN ${ExerciseTemplateEntity.tableName} AS template ON template.id = exercise.template_id
        WHERE $HISTORY_ACCESSIBLE AND $HISTORY_VISIBLE
    """.trimIndent()

    private val NORMALIZED_HISTORY_NAME = listOf(
        "ą" to "a", "Ą" to "a", "ć" to "c", "Ć" to "c", "ę" to "e", "Ę" to "e",
        "ł" to "l", "Ł" to "l", "ń" to "n", "Ń" to "n", "ó" to "o", "Ó" to "o",
        "ś" to "s", "Ś" to "s", "ź" to "z", "Ź" to "z", "ż" to "z", "Ż" to "z",
    ).fold("exercise.name_snapshot") { expression, (source, target) ->
        "replace($expression, '$source', '$target')"
    }.let { "lower($it)" }

    private val historyCodec = PowerSyncDataCodec()

    private fun String.normalizedForHistorySearch(): String =
        Normalizer.normalize(trim().lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace('ł', 'l')
            .replace(Regex("\\s+"), " ")

    private fun String.escapeLikePattern(): String =
        replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
