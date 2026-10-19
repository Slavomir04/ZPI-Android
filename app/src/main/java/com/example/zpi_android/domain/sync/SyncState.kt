package com.example.zpi_android.domain.sync

data class SyncState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val uploading: Boolean = false,
    val downloading: Boolean = false,
    val pendingChanges: Boolean = false,
    val hasSynced: Boolean = false,
    val lastSyncedAt: Long? = null,
    val error: String? = null
)