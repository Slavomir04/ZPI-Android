package com.example.zpi_android.data.powersync.sync

import com.example.zpi_android.domain.sync.ISyncRepository
import com.example.zpi_android.domain.sync.SyncState
import com.powersync.PowerSyncDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class PowerSyncRepository(
    private val database: PowerSyncDatabase,
    scope: CoroutineScope
) : ISyncRepository {

    override val syncState: StateFlow<SyncState> =
        database.currentStatus
            .asFlow()
            .map { status ->
                SyncState(
                    connected = status.connected,
                    connecting = status.connecting,
                    uploading = status.uploading,
                    downloading = status.downloading,
                    hasSynced = status.hasSynced == true,
                    lastSyncedAt = status.lastSyncedAt
                        ?.toEpochMilliseconds(),
                    error = status.anyError?.toString()
                )
            }
            .stateIn(
                scope = scope,
                started = SharingStarted.Eagerly,
                initialValue = database.currentStatus.let { status ->
                    SyncState(
                        connected = status.connected,
                        connecting = status.connecting,
                        uploading = status.uploading,
                        downloading = status.downloading,
                        hasSynced = status.hasSynced == true,
                        lastSyncedAt = status.lastSyncedAt
                            ?.toEpochMilliseconds(),
                        error = status.anyError?.toString()
                    )
                }
            )
}

