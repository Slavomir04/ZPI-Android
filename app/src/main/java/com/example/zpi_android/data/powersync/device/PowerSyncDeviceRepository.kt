package com.example.zpi_android.data.powersync.device

import com.example.zpi_android.data.powersync.device.queries.DeviceQueries
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.device.DeviceFilter
import com.example.zpi_android.domain.device.IDeviceRepository
import com.example.zpi_android.domain.pagination.Page
import com.powersync.PowerSyncDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

class PowerSyncDeviceRepository(
    private val database: PowerSyncDatabase,
) : IDeviceRepository {
    override suspend fun getAll(): List<Device> = DeviceQueries.findAll(database)

    override suspend fun search(filter: DeviceFilter, limit: Int, offset: Int): Page<List<Device>> {
        validateSearch(limit, offset)
        return DeviceQueries.search(database, filter, limit, offset)
    }

    override suspend fun getById(id: String): Device? = DeviceQueries.findById(database, id)

    override fun observeAll(): Flow<List<Device>> = DeviceQueries.observeAll(database).distinctUntilChanged()

    override fun observeSearch(filter: DeviceFilter, limit: Int, offset: Int): Flow<Page<List<Device>>> {
        validateSearch(limit, offset)
        return DeviceQueries.observeSearch(database, filter, limit, offset).distinctUntilChanged()
    }

    override fun observeById(id: String): Flow<Device?> =
        DeviceQueries.observeById(database, id).distinctUntilChanged()

    private fun validateSearch(limit: Int, offset: Int) {
        require(limit > 0) { "Device search limit must be positive" }
        require(offset >= 0) { "Device search offset must not be negative" }
    }
}
