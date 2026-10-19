package com.example.zpi_android.domain.device

import kotlinx.coroutines.flow.Flow

interface IDeviceRepository {
    /**
     * Gets a snapshot of all active devices, ordered by name and id.
     */
    suspend fun getAll(): List<Device>

    /**
     * Gets a snapshot of an active device, or null if it is unavailable.
     */
    suspend fun getById(id: String): Device?

    /** Emits the current active devices and subsequent changes, ordered by name and id. */
    fun observeAll(): Flow<List<Device>>

    /** Emits the current active device and subsequent changes, or null if it is unavailable. */
    fun observeById(id: String): Flow<Device?>
}
