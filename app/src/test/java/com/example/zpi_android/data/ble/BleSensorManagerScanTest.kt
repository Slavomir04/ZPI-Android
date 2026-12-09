package com.example.zpi_android.data.ble

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import com.example.zpi_android.ble.BleSensorManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.MockedConstruction
import org.mockito.Mockito.RETURNS_SELF
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.Mockito.withSettings
import java.util.UUID

class BleSensorManagerScanTest {
    private val context = mock(Context::class.java)
    private val bluetoothManager = mock(BluetoothManager::class.java)
    private val adapter = mock(BluetoothAdapter::class.java)
    private val scanner = mock(BluetoothLeScanner::class.java)
    private val filter = mock(ScanFilter::class.java)
    private val settings = mock(ScanSettings::class.java)
    private lateinit var manager: BleSensorManager

    @Before
    fun setUp() {
        `when`(context.getSystemService(Context.BLUETOOTH_SERVICE)).thenReturn(bluetoothManager)
        `when`(bluetoothManager.adapter).thenReturn(adapter)
        `when`(adapter.isEnabled).thenReturn(true)
        `when`(adapter.bluetoothLeScanner).thenReturn(scanner)
        manager = BleSensorManager(context)
    }

    @Test
    fun rejectsScanWhenBluetoothIsUnavailable() {
        `when`(bluetoothManager.adapter).thenReturn(null)
        manager = BleSensorManager(context)

        assertScanCannotStart("Bluetooth unavailable")
    }

    @Test
    fun rejectsScanWhenBluetoothIsDisabled() {
        `when`(adapter.isEnabled).thenReturn(false)

        assertScanCannotStart("Bluetooth disabled")
    }

    @Test
    fun rejectsScanWhenScannerIsUnavailable() {
        `when`(adapter.bluetoothLeScanner).thenReturn(null)

        assertScanCannotStart("BLE scanner unavailable")
    }

    @Test
    fun startsLowLatencyScanFilteredBySensorServiceUuid() {
        mockConstruction(ParcelUuid::class.java) { uuid, construction ->
            `when`(uuid.uuid).thenReturn(construction.arguments().single() as UUID)
        }.use { parcelUuids ->
            withScanBuilders { filterBuilder, settingsBuilder ->
                manager.startScanning()

                val callback = scanCallback()
                val serviceUuid = parcelUuids.constructed().single()
                assertEquals(UUID.fromString("7A200000-2A1B-4C3D-8E5F-123456789ABC"), serviceUuid.uuid)
                verify(filterBuilder.constructed().single()).setServiceUuid(serviceUuid)
                verify(settingsBuilder.constructed().single()).setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                verify(scanner).startScan(listOf(filter), settings, callback)
            }
        }
        assertEquals(BleScanState(isScanning = true), manager.scanStateFlow.value)
        assertEquals(emptyMap<String, DeviceInfo>(), devices())
    }

    @Test
    fun repeatedStartKeepsExistingResultsAndUsesOneScan() {
        val callback = startScan()
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, result(FIRST_ADDRESS, "Sensor 1"))

        manager.startScanning()

        verify(scanner).startScan(anyList(), any(ScanSettings::class.java), any(ScanCallback::class.java))
        assertEquals(BleScanState(isScanning = true), manager.scanStateFlow.value)
        assertEquals(mapOf(FIRST_ADDRESS to DeviceInfo(FIRST_ADDRESS, "Sensor 1")), devices())
    }

    @Test
    fun publishesNamedAndUnnamedDevicesAndDeduplicatesByAddress() {
        val callback = startScan()
        val firstDevice = DeviceInfo(FIRST_ADDRESS, "Sensor 1")
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, result(firstDevice.id, firstDevice.name))
        val firstSnapshot = devices()

        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, result(firstDevice.id, "New name"))
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, result(SECOND_ADDRESS, null))

        assertEquals(mapOf(FIRST_ADDRESS to firstDevice), firstSnapshot)
        assertEquals(mapOf(FIRST_ADDRESS to firstDevice, SECOND_ADDRESS to DeviceInfo(SECOND_ADDRESS)), devices())
    }

    @Test
    fun scanFailurePublishesErrorAndRestartClearsPreviousResultsAndError() {
        val callback = startScan()
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, result(FIRST_ADDRESS, "Sensor 1"))

        callback.onScanFailed(ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED)

        assertEquals(
            BleScanState(errorCode = ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED),
            manager.scanStateFlow.value
        )

        withScanBuilders { _, _ -> manager.startScanning() }

        verify(scanner, times(2)).startScan(anyList(), any(ScanSettings::class.java), any(ScanCallback::class.java))
        assertEquals(BleScanState(isScanning = true), manager.scanStateFlow.value)
        assertEquals(emptyMap<String, DeviceInfo>(), devices())
    }

    @Test
    fun startScanExceptionRestoresIdleStateAndPropagates() {
        val failure = SecurityException("Missing scan permission")
        doThrow(failure).`when`(scanner).startScan(anyList(), any(ScanSettings::class.java), any(ScanCallback::class.java))

        withScanBuilders { _, _ ->
            assertSame(failure, assertThrows(SecurityException::class.java) { manager.startScanning() })
        }

        assertEquals(BleScanState(), manager.scanStateFlow.value)
    }

    @Test
    fun stopsScanWithOriginalCallbackAndClearsScanningState() {
        val callback = startScan()

        manager.stopScanning()

        verify(scanner).stopScan(callback)
        assertEquals(BleScanState(), manager.scanStateFlow.value)
    }

    @Test
    fun stoppingBeforeStartLeavesScanIdle() {
        manager.stopScanning()

        verifyNoInteractions(scanner)
        assertEquals(BleScanState(), manager.scanStateFlow.value)
    }

    @Test
    fun stopScanExceptionStillClearsScanningState() {
        val callback = startScan()
        val failure = SecurityException("Scan permission revoked")
        doThrow(failure).`when`(scanner).stopScan(callback)

        assertSame(failure, assertThrows(SecurityException::class.java) { manager.stopScanning() })
        assertEquals(BleScanState(), manager.scanStateFlow.value)
    }

    private fun assertScanCannotStart(expectedMessage: String) {
        val failure = assertThrows(IllegalStateException::class.java) { manager.startScanning() }

        assertEquals(expectedMessage, failure.message)
        assertEquals(BleScanState(), manager.scanStateFlow.value)
        verifyNoInteractions(scanner)
    }

    private fun startScan(): ScanCallback {
        withScanBuilders { _, _ -> manager.startScanning() }
        return scanCallback()
    }

    private fun scanCallback(): ScanCallback {
        val callback = ArgumentCaptor.forClass(ScanCallback::class.java)
        verify(scanner).startScan(anyList(), any(ScanSettings::class.java), callback.capture())
        return callback.value
    }

    private fun withScanBuilders(
        test: (MockedConstruction<ScanFilter.Builder>, MockedConstruction<ScanSettings.Builder>) -> Unit
    ) {
        mockConstruction(ScanFilter.Builder::class.java, withSettings().defaultAnswer(RETURNS_SELF)) { builder, _ ->
            `when`(builder.build()).thenReturn(filter)
        }.use { filterBuilders ->
            mockConstruction(ScanSettings.Builder::class.java, withSettings().defaultAnswer(RETURNS_SELF)) { builder, _ ->
                `when`(builder.build()).thenReturn(settings)
            }.use { settingsBuilders ->
                test(filterBuilders, settingsBuilders)
            }
        }
    }

    private fun result(address: String, name: String?): ScanResult {
        val device = mock(BluetoothDevice::class.java)
        `when`(device.address).thenReturn(address)
        `when`(device.name).thenReturn(name)
        return mock(ScanResult::class.java).also { `when`(it.device).thenReturn(device) }
    }

    private fun devices(): Map<String, DeviceInfo> = manager.availableDevicesFlow.replayCache.single()

    private companion object {
        const val FIRST_ADDRESS = "00:11:22:33:44:55"
        const val SECOND_ADDRESS = "00:11:22:33:44:66"
    }
}
