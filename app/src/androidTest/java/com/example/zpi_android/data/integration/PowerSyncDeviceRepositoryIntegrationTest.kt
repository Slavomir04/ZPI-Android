package com.example.zpi_android.data.integration

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.zpi_android.domain.device.Device
import com.powersync.db.getString
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PowerSyncDeviceRepositoryIntegrationTest : LocalBackendIntegrationTest() {

    @Test
    fun shouldReturnDeviceDownloadedFromSupabaseWhenDeviceExists() = runBlocking {
        val expected = Device(uniqueId(), "Device ${uniqueId()}", "1.2.3")
        admin.insert("DEVICE", expected.toRow())
        val client = newClient()

        client.signUp()
        client.awaitSync()

        eventually {
            assertEquals(expected, client.devices.getById(expected.id))
        }
    }

    @Test
    fun shouldReturnNullWhenDeviceDoesNotExist() = runBlocking {
        val client = newClient()
        client.signUp()
        client.awaitSync()

        assertNull(client.devices.getById(uniqueId()))
    }

    @Test
    fun shouldReturnActiveDevicesOrderedByNameAndId() = runBlocking {
        val prefix = uniqueId()
        val expected = listOf(
            Device(uniqueId(), "$prefix B", "2.0.0"),
            Device(uniqueId(), "$prefix A", "1.0.0"),
            Device(uniqueId(), "$prefix A", "1.1.0"),
        )
        val deleted = Device(uniqueId(), "$prefix deleted", "0.0.1")
        admin.insert("DEVICE", deleted.toRow(System.currentTimeMillis()))
        expected.forEach { admin.insert("DEVICE", it.toRow()) }
        val client = newClient()
        client.signUp()
        client.awaitSync()
        val expectedIds = expected.map { it.id }.toSet()

        eventually {
            val actual = client.devices.getAll()
            assertEquals(
                expected.sortedWith(compareBy<Device> { it.name }.thenBy { it.id }),
                actual.filter { it.id in expectedIds },
            )
            assertFalse(actual.any { it.id == deleted.id })
            assertDeviceAbsentFromLocalDatabase(client, deleted.id)
        }
    }

    @Test
    fun shouldSkipDeviceDeletedBeforeFirstSync() = runBlocking {
        val deleted = Device(uniqueId(), "Deleted ${uniqueId()}", "1.0.0")
        val active = Device(uniqueId(), "Active ${uniqueId()}", "1.0.0")
        admin.insert("DEVICE", deleted.toRow(System.currentTimeMillis()))
        admin.insert("DEVICE", active.toRow())
        val client = newClient()
        client.signUp()
        client.awaitSync()

        eventually {
            assertEquals(active, client.devices.getById(active.id))
            assertDeviceAbsentFromLocalDatabase(client, deleted.id)
            assertNull(client.devices.getById(deleted.id))
        }
    }

    @Test
    fun shouldDownloadDeviceChangesMadeByAdminWhileUserIsSignedIn() = runBlocking {
        val original = Device(uniqueId(), "Original ${uniqueId()}", "1.0.0")
        admin.insert("DEVICE", original.toRow())
        val client = newClient()
        client.signUp()
        client.awaitSync()
        eventually {
            assertEquals(original, client.devices.getById(original.id))
        }
        val updated = original.copy(name = "Updated ${uniqueId()}", firmwareVersion = "2.1.0")

        admin.update("DEVICE", original.id, buildJsonObject {
            put("name", updated.name)
            put("firmware_version", updated.firmwareVersion)
        })

        eventually {
            assertEquals(updated, client.devices.getById(original.id))
            assertEquals(updated, client.devices.getAll().single { it.id == original.id })
        }
    }

    @Test
    fun shouldRemovePreviouslySyncedDeviceWhenAdminMarksItAsDeleted() = runBlocking {
        val device = Device(uniqueId(), "To delete ${uniqueId()}", "1.0.0")
        admin.insert("DEVICE", device.toRow())
        val client = newClient()
        client.signUp()
        client.awaitSync()
        eventually {
            assertEquals(device, client.devices.getById(device.id))
        }

        val deletedAt = System.currentTimeMillis()
        admin.update("DEVICE", device.id, buildJsonObject {
            put("deleted_at", deletedAt)
        })

        eventually {
            assertDeviceAbsentFromLocalDatabase(client, device.id)
            assertNull(client.devices.getById(device.id))
            assertFalse(client.devices.getAll().any { it.id == device.id })
        }
        val serverDevice = admin.rows("DEVICE", mapOf("id" to "eq.${device.id}")).single()
        assertEquals(deletedAt, serverDevice.getValue("deleted_at").jsonPrimitive.long)
    }

    private suspend fun assertDeviceAbsentFromLocalDatabase(client: RepositoryTestClient, id: String) {
        val localId = client.database.getOptional("SELECT id FROM DEVICE WHERE id = ?", listOf(id)) {
            it.getString("id")
        }
        assertNull("DEVICE $id remains in the local database", localId)
    }

    private fun Device.toRow(deletedAt: Long? = null): JsonObject = buildJsonObject {
        put("id", id)
        put("name", name)
        put("firmware_version", firmwareVersion)
        deletedAt?.let { put("deleted_at", it) }
    }
}
