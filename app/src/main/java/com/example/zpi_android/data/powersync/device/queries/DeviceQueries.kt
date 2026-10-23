package com.example.zpi_android.data.powersync.device.queries

import com.example.zpi_android.data.powersync.device.toDomain
import com.example.zpi_android.data.powersync.entity.DeviceEntity
import com.example.zpi_android.data.powersync.entity.DeviceEntity.Companion.toDeviceEntity
import com.example.zpi_android.domain.device.Device
import com.powersync.db.Queries
import com.powersync.db.SqlCursor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal object DeviceQueries {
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

    private fun toDevice(cursor: SqlCursor): Device = cursor.toDeviceEntity().toDomain()

    private val SELECT_ALL = "SELECT * FROM ${DeviceEntity.tableName} WHERE deleted_at IS NULL ORDER BY name, id"
    private val SELECT_BY_ID = "SELECT * FROM ${DeviceEntity.tableName} WHERE id = ? AND deleted_at IS NULL"
}
