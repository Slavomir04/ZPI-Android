package com.example.zpi_android.data.powersync.exercise.queries

import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.entity.DeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateDeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateDeviceEntity.Companion.toExerciseTemplateDeviceEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateEntity
import com.example.zpi_android.data.powersync.entity.ExerciseTemplateEntity.Companion.toExerciseTemplateEntity
import com.example.zpi_android.data.powersync.exercise.joinedDevice
import com.example.zpi_android.data.powersync.exercise.toDomain
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.powersync.db.Queries
import com.powersync.db.SqlCursor
import com.powersync.db.getString
import com.powersync.db.internal.ConnectionContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal object ExerciseTemplateQueries {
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

    fun findActiveDeviceIds(context: ConnectionContext, ids: Set<String>): Set<String> {
        if (ids.isEmpty()) return emptySet()
        return context.getAll(
            "SELECT id FROM ${DeviceEntity.tableName} WHERE deleted_at IS NULL AND id IN (${ids.joinToString { "?" }})",
            ids.toList(),
        ) { it.getString("id") }.toSet()
    }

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
