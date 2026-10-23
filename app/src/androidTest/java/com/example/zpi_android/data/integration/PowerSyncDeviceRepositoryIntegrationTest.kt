package com.example.zpi_android.data.integration

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.zpi_android.domain.device.Device
import com.powersync.db.getLongOptional
import com.powersync.db.getString
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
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
        expected.forEach { admin.insert("DEVICE", it.toRow()) }
        val deleted = Device(uniqueId(), "$prefix deleted", "0.0.1")
        val deletedAt = System.currentTimeMillis()
        admin.insert("DEVICE", deleted.toRow(deletedAt))
        val client = newClient()
        client.signUp()
        client.awaitSync()
        val expectedIds = expected.map { it.id }.toSet()

        eventually {
            assertDeviceTombstone(client, deleted.id, deletedAt)
            val actual = client.devices.getAll()
            assertEquals(
                expected.sortedWith(compareBy<Device> { it.name }.thenBy { it.id }),
                actual.filter { it.id in expectedIds },
            )
            assertFalse(actual.any { it.id == deleted.id })
        }
    }

    @Test
    fun shouldReturnNullWhenDeviceWasDeletedBeforeSynchronization() = runBlocking {
        val deleted = Device(uniqueId(), "Deleted ${uniqueId()}", "1.0.0")
        val deletedAt = System.currentTimeMillis()
        admin.insert("DEVICE", deleted.toRow(deletedAt))
        val client = newClient()
        client.signUp()
        client.awaitSync()

        eventually {
            assertDeviceTombstone(client, deleted.id, deletedAt)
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
    fun shouldHideDeviceWhenAdminMarksItAsDeleted() = runBlocking {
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
            assertDeviceTombstone(client, device.id, deletedAt)
            assertNull(client.devices.getById(device.id))
            assertFalse(client.devices.getAll().any { it.id == device.id })
        }
    }

    private suspend fun assertDeviceTombstone(client: RepositoryTestClient, id: String, deletedAt: Long) {
        assertEquals(
            listOf(id to deletedAt),
            client.database.getAll("SELECT id, deleted_at FROM DEVICE WHERE id = ?", listOf(id)) {
                it.getString("id") to it.getLongOptional("deleted_at")
            },
        )
    }

    private fun Device.toRow(deletedAt: Long? = null): JsonObject = buildJsonObject {
        put("id", id)
        put("name", name)
        put("firmware_version", firmwareVersion)
        deletedAt?.let { put("deleted_at", it) }
    }
}
