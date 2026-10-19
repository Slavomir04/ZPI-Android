package com.example.zpi_android.domain.sync

import kotlinx.coroutines.flow.StateFlow

interface ISyncRepository {
    /** Current synchronization status and subsequent changes. */
    val syncState: StateFlow<SyncState>
}
