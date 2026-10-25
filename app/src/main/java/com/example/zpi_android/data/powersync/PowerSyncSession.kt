package com.example.zpi_android.data.powersync

import android.content.Context
import android.content.SharedPreferences
import com.example.zpi_android.domain.auth.AuthUser
import com.example.zpi_android.domain.auth.AuthException
import com.powersync.PowerSyncDatabase
import com.powersync.connectors.PowerSyncBackendConnector
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PowerSyncSession internal constructor(
    private val database: PowerSyncDatabase,
    private val connector: PowerSyncBackendConnector,
    private val preferences: SharedPreferences,
) {
    constructor(
        database: PowerSyncDatabase,
        connector: PowerSyncBackendConnector,
        context: Context,
    ) : this(database, connector, context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE))

    private val mutex = Mutex()
    private var connectedUserId: String? = null

    fun cachedUser(): AuthUser? = preferences.getString(OWNER_ID, null)?.let {
        AuthUser(it, preferences.getString(OWNER_EMAIL, null))
    }

    /**
     * Activate user session.
     */
    suspend fun activate(user: AuthUser) = mutex.withLock {

        if (cachedUser()?.id != user.id) {
            database.disconnectAndClear()
            connectedUserId = null
        }
        saveOwner(user)
        connector.invalidateCredentials()
        if (connectedUserId != user.id) {
            database.connect(connector)
            connectedUserId = user.id
        }
    }

    /**
     * restore offline user and deactivate user session
     * @return [AuthUser] restored from memory
     */
    suspend fun restoreOfflineUser(): AuthUser? = mutex.withLock {
        database.disconnect()
        connector.invalidateCredentials()
        connectedUserId = null
        cachedUser()
    }

    suspend fun requireNoPendingUploads() = mutex.withLock {
        if (database.getCrudBatch(limit = 1) != null) {
            throw AuthException.PendingChanges()
        }
    }

    /**
     * Deactivate user session. Clear all data.
     */
    suspend fun clear() = mutex.withLock {
        database.disconnectAndClear()
        connector.invalidateCredentials()
        connectedUserId = null
        saveOwner(null)
    }

    private fun saveOwner(user: AuthUser?) {
        check(
            preferences.edit()
                .putString(OWNER_ID, user?.id)
                .putString(OWNER_EMAIL, user?.email)
                .commit(),
        ) { "Could not persist the PowerSync database owner" }
    }

    private companion object {
        const val OWNER_ID = "user_id"
        const val OWNER_EMAIL = "user_email"
        const val PREFERENCES_NAME = "powersync_owner"
    }
}
