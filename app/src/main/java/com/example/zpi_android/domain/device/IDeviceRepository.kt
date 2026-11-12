package com.example.zpi_android.domain.device

import com.example.zpi_android.domain.pagination.Page
import kotlinx.coroutines.flow.Flow

interface IDeviceRepository {
    /**
     * Gets a snapshot of all active devices, ordered by name and id.
     */
    suspend fun getAll(): List<Device>

    /**
     * Gets a filtered page of active devices, ordered by name and id.
     * @param filter conditions combined with AND; an empty filter accepts every active device
     * @param limit maximum number of devices to return; must be positive
     * @param offset number of matching devices to skip; must be non-negative
     * @return devices and pagination metadata for all matches, preserving totals for empty pages beyond the end
     * @throws IllegalArgumentException if limit is not positive or offset is negative
     */
    suspend fun search(
        filter: DeviceFilter = DeviceFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Page<List<Device>>

    /**
     * Gets a snapshot of an active device, or null if it is unavailable.
     */
    suspend fun getById(id: String): Device?

    /** Emits the current active devices and subsequent changes, ordered by name and id. */
    fun observeAll(): Flow<List<Device>>

    /**
     * Emits a filtered page of active devices and subsequent content or matching-total changes.
     * Orders by name and id and recomputes the page when devices are inserted, updated or deleted.
     * @param filter conditions combined with AND; an empty filter accepts every active device
     * @param limit maximum number of devices per emission; must be positive
     * @param offset number of matching devices to skip; must be non-negative
     * @return pages with matching totals, including when the visible items are unchanged or empty
     * @throws IllegalArgumentException immediately if limit is not positive or offset is negative
     */
    fun observeSearch(
        filter: DeviceFilter = DeviceFilter(),
        limit: Int = 20,
        offset: Int = 0,
    ): Flow<Page<List<Device>>>

    /** Emits the current active device and subsequent changes, or null if it is unavailable. */
    fun observeById(id: String): Flow<Device?>
}
