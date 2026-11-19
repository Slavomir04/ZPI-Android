package com.example.zpi_android.data.powersync.device

import com.example.zpi_android.data.powersync.device.queries.DeviceQueries
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.device.DeviceFilter
import com.example.zpi_android.domain.device.IDeviceRepository
import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.common.PageRequest
import com.powersync.PowerSyncDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

class PowerSyncDeviceRepository(
    private val database: PowerSyncDatabase,
) : IDeviceRepository {
    override suspend fun getAll(): List<Device> = DeviceQueries.findAll(database)

    override suspend fun search(filter: DeviceFilter, pageRequest: PageRequest): Page<Device> =
        DeviceQueries.search(database, filter, pageRequest)

    override suspend fun getById(id: String): Device? = DeviceQueries.findById(database, id)

    override fun observeAll(): Flow<List<Device>> = DeviceQueries.observeAll(database).distinctUntilChanged()

    override fun observeSearch(filter: DeviceFilter, pageRequest: PageRequest): Flow<Page<Device>> =
        DeviceQueries.observeSearch(database, filter, pageRequest).distinctUntilChanged()

    override fun observeById(id: String): Flow<Device?> =
        DeviceQueries.observeById(database, id).distinctUntilChanged()
}
