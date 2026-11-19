package com.example.zpi_android.domain.device

import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.common.PageRequest
import kotlinx.coroutines.flow.Flow

interface IDeviceRepository {
    /**
     * Gets a snapshot of all active devices, ordered by name and id.
     */
    suspend fun getAll(): List<Device>

    /**
     * Gets a filtered and sorted page of active devices.
     * @param filter filtering and sorting criteria
     * @param pageRequest requested page window
     * @return devices and pagination metadata for all matches
     */
    suspend fun search(
        filter: DeviceFilter = DeviceFilter(),
        pageRequest: PageRequest = PageRequest(),
    ): Page<Device>

    /**
     * Gets a snapshot of an active device, or null if it is unavailable.
     */
    suspend fun getById(id: String): Device?

    /** Emits the current active devices and subsequent changes, ordered by name and id. */
    fun observeAll(): Flow<List<Device>>

    /**
     * Emits a filtered and sorted page of active devices and subsequent changes.
     * @param filter filtering and sorting criteria
     * @param pageRequest requested page window
     * @return pages with matching totals, including empty pages
     */
    fun observeSearch(
        filter: DeviceFilter = DeviceFilter(),
        pageRequest: PageRequest = PageRequest(),
    ): Flow<Page<Device>>

    /** Emits the current active device and subsequent changes, or null if it is unavailable. */
    fun observeById(id: String): Flow<Device?>
}
