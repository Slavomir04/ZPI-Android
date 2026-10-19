package com.example.zpi_android.data.integration

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PowerSyncSyncRepositoryIntegrationTest : LocalBackendIntegrationTest() {

    @Test
    fun shouldReportDisconnectedStateBeforeUserSignsIn() = runBlocking {
        val client = newClient()

        val state = withTimeout(SYNC_TIMEOUT_MILLIS) {
            client.sync.syncState.first { !it.connected && !it.connecting }
        }

        assertFalse(state.uploading)
        assertFalse(state.downloading)
        assertFalse(state.hasSynced)
        assertNull(state.lastSyncedAt)
        assertNull(state.error)
    }

    @Test
    fun shouldReportConnectedStateAndSyncTimestampAfterUserSignsIn() = runBlocking {
        val client = newClient()

        client.signUp()
        client.awaitSync()
        val state = withTimeout(SYNC_TIMEOUT_MILLIS) {
            client.sync.syncState.first {
                it.connected && it.hasSynced && it.lastSyncedAt != null
            }
        }

        assertTrue(state.connected)
        assertTrue(state.hasSynced)
        assertNotNull(state.lastSyncedAt)
        assertTrue(checkNotNull(state.lastSyncedAt) > 0)
        assertNull(state.error)
    }

    @Test
    fun shouldKeepLastSyncTimestampWhenSessionIsDisconnected() = runBlocking {
        val client = newClient()
        val user = client.signUp()
        client.awaitSync()
        val synced = withTimeout(SYNC_TIMEOUT_MILLIS) {
            client.sync.syncState.first {
                it.connected && it.hasSynced && it.lastSyncedAt != null
            }
        }

        val cachedUser = client.session.restoreOfflineUser()
        val disconnected = withTimeout(SYNC_TIMEOUT_MILLIS) {
            client.sync.syncState.first { !it.connected && !it.connecting }
        }

        assertEquals(user, cachedUser)
        assertTrue(disconnected.hasSynced)
        assertNotNull(disconnected.lastSyncedAt)
        assertTrue(checkNotNull(disconnected.lastSyncedAt) >= checkNotNull(synced.lastSyncedAt))
        assertFalse(disconnected.uploading)
        assertFalse(disconnected.downloading)
    }

    @Test
    fun shouldReportDisconnectedStateAfterUserSignsOut() = runBlocking {
        val client = newClient()
        client.signUp()
        client.awaitSync()
        withTimeout(SYNC_TIMEOUT_MILLIS) {
            client.sync.syncState.first { it.connected && it.hasSynced }
        }

        client.signOut()
        val state = withTimeout(SYNC_TIMEOUT_MILLIS) {
            client.sync.syncState.first {
                !it.connected && !it.connecting && !it.hasSynced && it.lastSyncedAt == null
            }
        }

        assertNull(client.auth.user.value)
        assertFalse(state.uploading)
        assertFalse(state.downloading)
        assertFalse(state.hasSynced)
        assertNull(state.lastSyncedAt)
        assertNull(state.error)
    }

    private companion object {
        const val SYNC_TIMEOUT_MILLIS = 60_000L
    }
}
