package com.example.zpi_android.data.powersync.device.queries

import com.example.zpi_android.data.powersync.device.DeviceEntity
import com.example.zpi_android.data.powersync.device.DeviceEntity.Companion.toDeviceEntity
import com.example.zpi_android.data.powersync.device.toDomain
import com.example.zpi_android.data.powersync.toSql
import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.common.PageRequest
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.device.DeviceFilter
import com.powersync.db.Queries
import com.powersync.db.SqlCursor
import com.powersync.db.getLong
import com.powersync.db.getString
import com.powersync.db.getStringOptional
import com.powersync.db.internal.ConnectionContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal object DeviceQueries {
    private const val ID_BATCH_SIZE = 900

    fun findExistingIds(context: ConnectionContext, ids: Set<String>): Set<String> =
        ids.chunked(ID_BATCH_SIZE).flatMap { batch ->
            context.getAll(
                "SELECT id FROM ${DeviceEntity.tableName} WHERE id IN (${batch.joinToString { "?" }})",
                batch,
            ) { it.getString("id") }
        }.toSet()

    suspend fun findAll(queries: Queries): List<Device> = queries.getAll(
        SELECT_ALL,
        mapper = ::toDevice,
    )

    suspend fun findById(queries: Queries, id: String): Device? = queries.getOptional(
        SELECT_BY_ID,
        listOf(id),
        mapper = ::toDevice,
    )

    fun observeAll(queries: Queries): Flow<List<Device>> = queries.watch(SELECT_ALL, mapper = ::toDevice)

    fun observeById(queries: Queries, id: String): Flow<Device?> = queries.watch(
        SELECT_BY_ID,
        listOf(id),
        mapper = ::toDevice,
    ).map { it.firstOrNull() }

    suspend fun search(queries: Queries, filter: DeviceFilter, pageRequest: PageRequest): Page<Device> {
        val query = searchQuery(filter, pageRequest)
        return queries.getAll(query.sql, query.parameters, mapper = ::toSearchRow).toPage(pageRequest)
    }

    fun observeSearch(queries: Queries, filter: DeviceFilter, pageRequest: PageRequest): Flow<Page<Device>> {
        val query = searchQuery(filter, pageRequest)
        return queries.watch(query.sql, query.parameters, mapper = ::toSearchRow).map { it.toPage(pageRequest) }
    }

    private fun searchQuery(filter: DeviceFilter, pageRequest: PageRequest): SearchQuery {
        val parameters = mutableListOf<Any?>()
        val where = filter.where.toSql { condition -> conditionSql(condition, parameters) }
        val sortColumn = when (filter.sort.column) {
            DeviceFilter.Column.NAME -> "name"
            DeviceFilter.Column.FIRMWARE_VERSION -> "firmware_version"
        }
        val direction = if (filter.sort.ascending) "ASC" else "DESC"
        return SearchQuery(
            sql = """
                WITH matching_devices AS (
                    SELECT * FROM ${DeviceEntity.tableName}
                    WHERE deleted_at IS NULL AND $where
                ), page_devices AS (
                    SELECT * FROM matching_devices ORDER BY $sortColumn $direction, id LIMIT ? OFFSET ?
                )
                SELECT page_devices.*, totals.total_items
                FROM (SELECT COUNT(*) AS total_items FROM matching_devices) AS totals
                LEFT JOIN page_devices ON 1 = 1
                ORDER BY page_devices.$sortColumn $direction, page_devices.id
            """.trimIndent(),
            parameters = parameters + listOf(pageRequest.limit, pageRequest.offset),
        )
    }

    private fun conditionSql(condition: DeviceFilter.Condition, parameters: MutableList<Any?>): String =
        when (condition) {
            is DeviceFilter.NameLike -> {
                parameters += condition.pattern
                "name LIKE ? ESCAPE '\\'"
            }
            is DeviceFilter.FirmwareVersionIs -> {
                parameters += condition.version
                "firmware_version = ?"
            }
        }

    private data class SearchQuery(val sql: String, val parameters: List<Any?>)

    private data class SearchRow(val device: Device?, val totalItems: Long)

    private fun toSearchRow(cursor: SqlCursor): SearchRow = SearchRow(
        device = cursor.getStringOptional("id")?.let { toDevice(cursor) },
        totalItems = cursor.getLong("total_items"),
    )

    private fun List<SearchRow>.toPage(pageRequest: PageRequest): Page<Device> = Page(
        items = mapNotNull { it.device },
        limit = pageRequest.limit,
        offset = pageRequest.offset,
        totalItems = first().totalItems,
    )

    private fun toDevice(cursor: SqlCursor): Device = cursor.toDeviceEntity().toDomain()

    private val SELECT_ALL = "SELECT * FROM ${DeviceEntity.tableName} WHERE deleted_at IS NULL ORDER BY name, id"
    private val SELECT_BY_ID = "SELECT * FROM ${DeviceEntity.tableName} WHERE id = ? AND deleted_at IS NULL"
}
