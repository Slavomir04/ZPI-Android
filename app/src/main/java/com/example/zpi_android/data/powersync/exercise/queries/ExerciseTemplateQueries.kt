package com.example.zpi_android.data.powersync.exercise.queries

import com.example.zpi_android.data.powersync.dateRangeSql
import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.entity.DeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateDeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateDeviceEntity.Companion.toExerciseTemplateDeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateEntity.Companion.toExerciseTemplateEntity
import com.example.zpi_android.data.powersync.exercise.joinedDevice
import com.example.zpi_android.data.powersync.exercise.toDomain
import com.example.zpi_android.data.powersync.toSql
import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.common.PageRequest
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.ExerciseTemplateFilter
import com.powersync.db.Queries
import com.powersync.db.SqlCursor
import com.powersync.db.getLong
import com.powersync.db.getString
import com.powersync.db.getStringOptional
import com.powersync.db.internal.ConnectionContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal object ExerciseTemplateQueries {
    private const val ID_BATCH_SIZE = 900

    fun findEntityById(context: ConnectionContext, id: String): ExerciseTemplateEntity? = context.getOptional(
        "SELECT * FROM ${ExerciseTemplateEntity.tableName} WHERE id = ?",
        listOf(id),
    ) { it.toExerciseTemplateEntity() }

    fun findEntityForExercise(context: ConnectionContext, exerciseId: String): ExerciseTemplateEntity? =
        context.getOptional(
            """
                SELECT template.* FROM ${ExerciseTemplateEntity.tableName} AS template
                INNER JOIN ${ExerciseEntity.tableName} AS exercise ON exercise.template_id = template.id
                WHERE exercise.id = ?
            """.trimIndent(),
            listOf(exerciseId),
        ) { it.toExerciseTemplateEntity() }

    fun findExistingDeviceIds(context: ConnectionContext, ids: Set<String>): Set<String> =
        ids.chunked(ID_BATCH_SIZE).flatMap { batch ->
            context.getAll(
                "SELECT id FROM ${DeviceEntity.tableName} WHERE deleted_at IS NULL AND id IN (${batch.joinToString { "?" }})",
                batch,
            ) { it.getString("id") }
        }.toSet()

    fun findDeviceLinks(context: ConnectionContext, templateId: String): List<ExerciseTemplateDeviceEntity> =
        context.getAll(
            "SELECT * FROM ${ExerciseTemplateDeviceEntity.tableName} WHERE id_exercise_template = ?",
            listOf(templateId),
        ) { it.toExerciseTemplateDeviceEntity() }

    fun insert(context: ConnectionContext, template: ExerciseTemplate, sequenceJson: String) {
        context.execute(
            """
                INSERT INTO ${ExerciseTemplateEntity.tableName}
                    (id, user_id, name, description, min_app_version, sequence_json, created_at, updated_at, deleted_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            listOf(template.id) + template.toValues(sequenceJson),
        )
    }

    fun update(context: ConnectionContext, template: ExerciseTemplate, sequenceJson: String) {
        context.execute(
            """
                UPDATE ${ExerciseTemplateEntity.tableName} SET user_id = ?, name = ?, description = ?, min_app_version = ?,
                    sequence_json = ?, created_at = ?, updated_at = ?, deleted_at = ? WHERE id = ?
            """.trimIndent(),
            template.toValues(sequenceJson) + template.id,
        )
    }

    fun deleteDeviceLink(context: ConnectionContext, id: String) {
        context.execute("DELETE FROM ${ExerciseTemplateDeviceEntity.tableName} WHERE id = ?", listOf(id))
    }

    fun insertDeviceLink(context: ConnectionContext, id: String, templateId: String, deviceId: String) {
        context.execute(
            "INSERT INTO ${ExerciseTemplateDeviceEntity.tableName} (id, id_exercise_template, id_device) VALUES (?, ?, ?)",
            listOf(id, templateId, deviceId),
        )
    }

    suspend fun findById(queries: Queries, id: String, userId: String?): ExerciseTemplate? = queries.getAll(
        SELECT_BY_ID,
        listOf(id, userId),
        mapper = ::toRow,
    ).toTemplates().firstOrNull()

    suspend fun findAvailable(queries: Queries, userId: String?): List<ExerciseTemplate> = queries.getAll(
        SELECT_AVAILABLE,
        listOf(userId),
        mapper = ::toRow,
    ).toTemplates()

    suspend fun findByIds(queries: Queries, ids: List<String>, userId: String?): List<ExerciseTemplate> =
        ids.distinct().chunked(ID_BATCH_SIZE).flatMap { batch ->
            val templates = queries.getAll(
                "$TEMPLATES WHERE $ACCESSIBLE AND template.id IN (${batch.joinToString { "?" }}) ORDER BY device.id",
                listOf(userId) + batch,
                mapper = ::toRow,
            ).toTemplates().associateBy { it.id }
            batch.mapNotNull(templates::get)
        }

    fun observeById(queries: Queries, id: String, userId: String?): Flow<ExerciseTemplate?> = queries.watch(
        SELECT_BY_ID,
        listOf(id, userId),
        mapper = ::toRow,
    ).map { it.toTemplates().firstOrNull() }

    fun observeAvailable(queries: Queries, userId: String?): Flow<List<ExerciseTemplate>> = queries.watch(
        SELECT_AVAILABLE,
        listOf(userId),
        mapper = ::toRow,
    ).map { it.toTemplates() }

    suspend fun search(
        queries: Queries,
        userId: String?,
        filter: ExerciseTemplateFilter,
        pageRequest: PageRequest,
    ): Page<ExerciseTemplate> {
        val query = searchQuery(userId, filter, pageRequest)
        return queries.getAll(query.sql, query.parameters, mapper = ::toSearchRow).toPage(pageRequest)
    }

    fun observeSearch(
        queries: Queries,
        userId: String?,
        filter: ExerciseTemplateFilter,
        pageRequest: PageRequest,
    ): Flow<Page<ExerciseTemplate>> {
        val query = searchQuery(userId, filter, pageRequest)
        return queries.watch(query.sql, query.parameters, mapper = ::toSearchRow).map { it.toPage(pageRequest) }
    }

    private fun searchQuery(userId: String?, filter: ExerciseTemplateFilter, pageRequest: PageRequest): SearchQuery {
        val parameters = mutableListOf<Any?>(userId)
        val where = filter.where.toSql { condition -> conditionSql(condition, parameters) }
        val sortColumn = when (filter.sort.column) {
            ExerciseTemplateFilter.Column.NAME -> "name"
            ExerciseTemplateFilter.Column.UPDATED_AT -> "updated_at"
            ExerciseTemplateFilter.Column.CREATED_AT -> "created_at"
        }
        val direction = if (filter.sort.ascending) "ASC" else "DESC"
        return SearchQuery(
            sql = """
                WITH matching_templates AS (
                    SELECT template.id, template.$sortColumn
                    FROM ${ExerciseTemplateEntity.tableName} AS template
                    WHERE $ACCESSIBLE AND $where
                ), page_templates AS (
                    SELECT id FROM matching_templates ORDER BY $sortColumn $direction, id LIMIT ? OFFSET ?
                ), template_rows AS (
                    $TEMPLATES
                    WHERE template.id IN (SELECT id FROM page_templates)
                )
                SELECT template_rows.*, totals.total_items
                FROM (SELECT COUNT(*) AS total_items FROM matching_templates) AS totals
                LEFT JOIN template_rows ON 1 = 1
                ORDER BY template_rows.$sortColumn $direction, template_rows.id, template_rows.device_id
            """.trimIndent(),
            parameters = parameters + listOf(pageRequest.limit, pageRequest.offset),
        )
    }

    private fun conditionSql(condition: ExerciseTemplateFilter.Condition, parameters: MutableList<Any?>): String =
        when (condition) {
            is ExerciseTemplateFilter.NameLike -> {
                parameters += condition.pattern
                "template.name LIKE ? ESCAPE '\\'"
            }
            is ExerciseTemplateFilter.SupportsAppVersion -> {
                parameters += condition.version
                "template.min_app_version IS NULL OR template.min_app_version <= ?"
            }
            is ExerciseTemplateFilter.RequiredDevicesAvailable -> {
                parameters.addAll(condition.ids)
                requiredDevicesSql(condition.ids)
            }
            is ExerciseTemplateFilter.CreatedAt ->
                dateRangeSql("template.created_at", condition.from, condition.before, parameters)
            is ExerciseTemplateFilter.UpdatedAt ->
                dateRangeSql("template.updated_at", condition.from, condition.before, parameters)
        }

    private fun requiredDevicesSql(deviceIds: Set<String>): String {
        val outsideAvailableDevices = if (deviceIds.isEmpty()) "" else {
            "AND required_device.id NOT IN (${deviceIds.joinToString { "?" }})"
        }
        return """
            NOT EXISTS (
                SELECT 1 FROM ${ExerciseTemplateDeviceEntity.tableName} AS required_link
                INNER JOIN ${DeviceEntity.tableName} AS required_device
                    ON required_device.id = required_link.id_device AND required_device.deleted_at IS NULL
                WHERE required_link.id_exercise_template = template.id
                $outsideAvailableDevices
            )
        """.trimIndent()
    }

    private data class SearchQuery(val sql: String, val parameters: List<Any?>)

    private data class SearchRow(val template: TemplateRow?, val totalItems: Long)

    private fun toSearchRow(cursor: SqlCursor): SearchRow = SearchRow(
        template = cursor.getStringOptional("id")?.let { toRow(cursor) },
        totalItems = cursor.getLong("total_items"),
    )

    private fun List<SearchRow>.toPage(pageRequest: PageRequest): Page<ExerciseTemplate> = Page(
        items = mapNotNull { it.template }.toTemplates(),
        limit = pageRequest.limit,
        offset = pageRequest.offset,
        totalItems = first().totalItems,
    )

    fun deleteWithChildren(context: ConnectionContext, id: String) {
        // PowerSync tables are views, so child deletes are explicit and uploaded in this order.
        context.execute(
            "DELETE FROM ${DataEntity.tableName} WHERE exercise_id IN (SELECT id FROM ${ExerciseEntity.tableName} WHERE template_id = ?)",
            listOf(id),
        )
        context.execute("DELETE FROM ${ExerciseEntity.tableName} WHERE template_id = ?", listOf(id))
        context.execute("DELETE FROM ${ExerciseTemplateDeviceEntity.tableName} WHERE id_exercise_template = ?", listOf(id))
        context.execute("DELETE FROM ${ExerciseTemplateEntity.tableName} WHERE id = ?", listOf(id))
    }

    private fun ExerciseTemplate.toValues(sequenceJson: String): List<Any?> = listOf(
        userId, name, description, minAppVersion, sequenceJson,
        createdAt.toEpochMilliseconds(), updatedAt.toEpochMilliseconds(), deletedAt?.toEpochMilliseconds(),
    )

    private fun toRow(cursor: SqlCursor) = TemplateRow(
        template = cursor.toExerciseTemplateEntity(),
        device = cursor.joinedDevice(),
    )

    private data class TemplateRow(val template: ExerciseTemplateEntity, val device: Device?)

    private fun List<TemplateRow>.toTemplates(): List<ExerciseTemplate> = groupBy { it.template.id }.values.map { rows ->
        rows.first().template.toDomain(requiredDevices = rows.mapNotNull { it.device }.distinctBy { it.id })
    }

    private const val ACCESSIBLE = "template.deleted_at IS NULL AND (template.user_id IS NULL OR template.user_id = ?)"
    private val TEMPLATES = """
        SELECT template.*, device.id AS device_id, device.name AS device_name,
            device.firmware_version AS device_firmware_version
        FROM ${ExerciseTemplateEntity.tableName} AS template
        LEFT JOIN ${ExerciseTemplateDeviceEntity.tableName} AS link ON link.id_exercise_template = template.id
        LEFT JOIN ${DeviceEntity.tableName} AS device ON device.id = link.id_device AND device.deleted_at IS NULL
    """.trimIndent()

    private val SELECT_BY_ID = "$TEMPLATES WHERE template.id = ? AND $ACCESSIBLE ORDER BY device.id"
    private val SELECT_AVAILABLE =
        "$TEMPLATES WHERE $ACCESSIBLE ORDER BY template.updated_at DESC, template.id, device.id"
}
