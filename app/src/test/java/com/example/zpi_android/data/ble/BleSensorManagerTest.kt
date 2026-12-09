package com.example.zpi_android.data.ble

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.example.zpi_android.ble.BleSensorManager
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.ble.DeviceConnectionState.DEVICE_STATE_CONNECTED
import com.example.zpi_android.data.ble.DeviceConnectionState.DEVICE_STATE_CONNECTING
import com.example.zpi_android.data.ble.DeviceConnectionState.DEVICE_STATE_DISCONNECTED
import com.example.zpi_android.data.ble.DeviceConnectionState.DEVICE_STATE_DISCONNECTING
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.same
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.util.UUID

@Suppress("DEPRECATION")
@OptIn(ExperimentalCoroutinesApi::class)
class BleSensorManagerTest {
    private val context = mock(Context::class.java)
    private val bluetoothManager = mock(BluetoothManager::class.java)
    private val adapter = mock(BluetoothAdapter::class.java)
    private lateinit var manager: BleSensorManager

    @Before
    fun setUp() {
        `when`(context.getSystemService(Context.BLUETOOTH_SERVICE)).thenReturn(bluetoothManager)
        `when`(bluetoothManager.adapter).thenReturn(adapter)
        `when`(adapter.isEnabled).thenReturn(true)
        manager = BleSensorManager(context)
    }

    @Test
    fun rejectsConnectionWhenBluetoothIsUnavailable() {
        `when`(bluetoothManager.adapter).thenReturn(null)
        manager = BleSensorManager(context)

        assertConnectionCannotStart("Bluetooth unavailable")
    }

    @Test
    fun rejectsConnectionWhenBluetoothIsDisabled() {
        `when`(adapter.isEnabled).thenReturn(false)

        assertConnectionCannotStart("Bluetooth disabled")
    }

    @Test
    fun publishesConnectingThenConnectedAndDiscoversServicesWithHighPriority() {
        val sensor = sensor()
        val callback = connect(sensor)

        assertEquals(1, manager.deviceCount)
        val connecting = states()
        assertEquals(mapOf(sensor.address to DEVICE_STATE_CONNECTING), connecting)

        callback.onConnectionStateChange(sensor.gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)

        assertEquals(mapOf(sensor.address to DEVICE_STATE_CONNECTED), states())
        assertEquals(mapOf(sensor.address to DEVICE_STATE_CONNECTING), connecting)
        inOrder(sensor.gatt).apply {
            verify(sensor.gatt).requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
            verify(sensor.gatt).discoverServices()
        }
    }

    @Test
    fun ignoresDuplicateConnectionWhileADeviceIsConnecting() {
        val sensor = sensor()
        connect(sensor)

        manager.connect(sensor.address)

        verify(adapter).getRemoteDevice(sensor.address)
        assertEquals(1, manager.deviceCount)
        assertEquals(mapOf(sensor.address to DEVICE_STATE_CONNECTING), states())
    }

    @Test
    fun rejectsConnectionsAtTheLimitAndFreesSlotAfterDisconnection() {
        manager.maxDeviceCount = 1
        val first = sensor()
        val second = sensor(SECOND_ADDRESS)
        val callback = connect(first)

        manager.connect(second.address)

        verify(adapter, never()).getRemoteDevice(second.address)
        assertEquals(mapOf(first.address to DEVICE_STATE_CONNECTING), states())

        callback.onConnectionStateChange(first.gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED)

        verify(first.gatt).close()
        assertEquals(0, manager.deviceCount)
        assertEquals(mapOf(first.address to DEVICE_STATE_DISCONNECTED), states())

        connect(second)

        assertEquals(1, manager.deviceCount)
        assertEquals(
            mapOf(first.address to DEVICE_STATE_DISCONNECTED, second.address to DEVICE_STATE_CONNECTING),
            states()
        )
    }

    @Test
    fun nullGattRestoresDisconnectedState() {
        val sensor = sensor()
        `when`(sensor.device.connectGatt(same(context), eq(false), any(BluetoothGattCallback::class.java)))
            .thenReturn(null)

        assertThrows(IllegalStateException::class.java) { manager.connect(sensor.address) }

        assertEquals(mapOf(sensor.address to DEVICE_STATE_DISCONNECTED), states())
        assertEquals(0, manager.deviceCount)
    }

    @Test
    fun connectExceptionRestoresDisconnectedStateAndAllowsRetry() {
        val sensor = sensor()
        val failure = SecurityException("Missing connect permission")
        `when`(sensor.device.connectGatt(same(context), eq(false), any(BluetoothGattCallback::class.java)))
            .thenThrow(failure)
            .thenReturn(sensor.gatt)

        assertSame(failure, assertThrows(SecurityException::class.java) { manager.connect(sensor.address) })
        assertEquals(mapOf(sensor.address to DEVICE_STATE_DISCONNECTED), states())
        assertEquals(0, manager.deviceCount)

        manager.connect(sensor.address)

        assertEquals(mapOf(sensor.address to DEVICE_STATE_CONNECTING), states())
        assertEquals(1, manager.deviceCount)
    }

    @Test
    fun ignoresSuccessfulCallbacksWithIntermediateGattStates() {
        val sensor = sensor()
        val callback = connect(sensor)

        callback.onConnectionStateChange(sensor.gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTING)
        callback.onConnectionStateChange(sensor.gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTING)

        assertEquals(mapOf(sensor.address to DEVICE_STATE_CONNECTING), states())
        assertEquals(1, manager.deviceCount)
        verify(sensor.gatt, never()).close()
        verify(sensor.gatt, never()).discoverServices()
    }

    @Test
    fun gattFailureClosesConnectionEvenWithConnectedState() {
        val sensor = sensor()
        val callback = connect(sensor)

        callback.onConnectionStateChange(sensor.gatt, BluetoothGatt.GATT_FAILURE, BluetoothProfile.STATE_CONNECTED)

        verify(sensor.gatt).close()
        verify(sensor.gatt, never()).discoverServices()
        assertEquals(mapOf(sensor.address to DEVICE_STATE_DISCONNECTED), states())
        assertEquals(0, manager.deviceCount)
    }

    @Test
    fun disconnectWaitsForGattCallbackBeforeClosingConnection() {
        val sensor = sensor()
        val callback = connect(sensor)

        manager.disconnect(sensor.address)

        verify(sensor.gatt).disconnect()
        verify(sensor.gatt, never()).close()
        assertEquals(mapOf(sensor.address to DEVICE_STATE_DISCONNECTING), states())
        assertEquals(1, manager.deviceCount)

        callback.onConnectionStateChange(sensor.gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED)

        verify(sensor.gatt).close()
        assertEquals(mapOf(sensor.address to DEVICE_STATE_DISCONNECTED), states())
        assertEquals(0, manager.deviceCount)
    }

    @Test
    fun disconnectAllRequestsDisconnectionForEveryActiveDevice() {
        val first = sensor()
        val second = sensor(SECOND_ADDRESS)
        val firstCallback = connect(first)
        connect(second)

        manager.disconnectAll()

        verify(first.gatt).disconnect()
        verify(second.gatt).disconnect()
        assertEquals(2, manager.deviceCount)
        assertEquals(
            mapOf(first.address to DEVICE_STATE_DISCONNECTING, second.address to DEVICE_STATE_DISCONNECTING),
            states()
        )

        firstCallback.onConnectionStateChange(first.gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED)

        assertEquals(1, manager.deviceCount)
        assertEquals(
            mapOf(first.address to DEVICE_STATE_DISCONNECTED, second.address to DEVICE_STATE_DISCONNECTING),
            states()
        )
    }

    @Test
    fun disconnectAndRateChangeWithNoActiveConnectionsAreNoOps() {
        val sensor = sensor()

        manager.disconnect(sensor.address)
        manager.disconnectAll()
        manager.setRefreshRate(sensor.address, 50)

        verifyNoInteractions(sensor.gatt)
        assertEquals(emptyMap<String, DeviceConnectionState>(), states())
        assertEquals(0, manager.deviceCount)
    }

    @Test
    fun writesDefaultAndRequestedRefreshRatesAsSingleBytes() {
        val sensor = sensor()
        val characteristic = mock(BluetoothGattCharacteristic::class.java)
        `when`(service(sensor.gatt).getCharacteristic(RATE_UUID)).thenReturn(characteristic)

        connect(sensor)
        manager.setRefreshRate(sensor.address, 200.toByte())

        inOrder(characteristic, sensor.gatt).apply {
            verify(characteristic).setValue(byteArrayOf(100))
            verify(sensor.gatt).writeCharacteristic(characteristic)
            verify(characteristic).setValue(byteArrayOf(200.toByte()))
            verify(sensor.gatt).writeCharacteristic(characteristic)
        }
    }

    @Test
    fun skipsRateWriteWithoutServiceOrRateCharacteristic() {
        val sensor = sensor()
        connect(sensor)

        manager.setRefreshRate(sensor.address, 50)
        val service = service(sensor.gatt)
        manager.setRefreshRate(sensor.address, 50)

        verify(service).getCharacteristic(RATE_UUID)
        verify(sensor.gatt, never()).writeCharacteristic(any(BluetoothGattCharacteristic::class.java))
    }

    @Test
    fun ignoresFailedServiceDiscovery() {
        val sensor = sensor()
        val callback = connect(sensor)
        clearInvocations(sensor.gatt)

        callback.onServicesDiscovered(sensor.gatt, BluetoothGatt.GATT_FAILURE)

        verifyNoInteractions(sensor.gatt)
    }

    @Test
    fun skipsNotificationsWhenSensorServiceIsMissing() {
        val sensor = sensor()
        val callback = connect(sensor)
        clearInvocations(sensor.gatt)

        callback.onServicesDiscovered(sensor.gatt, BluetoothGatt.GATT_SUCCESS)

        verify(sensor.gatt).getService(manager.SERVICE_UUID)
        verifyNoNotifications(sensor.gatt)
    }

    @Test
    fun skipsNotificationsWhenDataCharacteristicIsMissing() {
        val sensor = sensor()
        val callback = connect(sensor)
        val service = service(sensor.gatt)

        callback.onServicesDiscovered(sensor.gatt, BluetoothGatt.GATT_SUCCESS)

        verify(service).getCharacteristic(DATA_UUID)
        verifyNoNotifications(sensor.gatt)
    }

    @Test
    fun enablesLocalNotificationsWhenDescriptorIsMissing() {
        val sensor = sensor()
        val callback = connect(sensor)
        val data = characteristic(DATA_UUID)
        `when`(service(sensor.gatt).getCharacteristic(DATA_UUID)).thenReturn(data)

        callback.onServicesDiscovered(sensor.gatt, BluetoothGatt.GATT_SUCCESS)

        verify(sensor.gatt).setCharacteristicNotification(data, true)
        verify(data).getDescriptor(CCCD_UUID)
        verify(sensor.gatt, never()).writeDescriptor(any(BluetoothGattDescriptor::class.java))
    }

    @Test
    fun enablesNotificationsAndWritesClientConfigurationDescriptor() {
        val sensor = sensor()
        val callback = connect(sensor)
        val data = characteristic(DATA_UUID)
        val descriptor = mock(BluetoothGattDescriptor::class.java)
        `when`(service(sensor.gatt).getCharacteristic(DATA_UUID)).thenReturn(data)
        `when`(data.getDescriptor(CCCD_UUID)).thenReturn(descriptor)

        callback.onServicesDiscovered(sensor.gatt, BluetoothGatt.GATT_SUCCESS)

        inOrder(sensor.gatt, descriptor).apply {
            verify(sensor.gatt).setCharacteristicNotification(data, true)
            verify(descriptor).setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            verify(sensor.gatt).writeDescriptor(descriptor)
        }
    }

    @Test
    fun decodesUnsignedFieldsAndSignedAxesFromNotificationPayload() = runTest {
        val sensor = sensor()
        val callback = connect(sensor)
        val data = characteristic(DATA_UUID)
        val samples = recordSamples()

        withAndroidClock {
            callback.onCharacteristicChanged(sensor.gatt, data, packet())
        }
        runCurrent()

        assertEquals(listOf(expectedSample(sensor.address)), samples)
    }

    @Test
    fun legacyNotificationDecodesBytesFromCharacteristicValue() = runTest {
        val sensor = sensor(SECOND_ADDRESS)
        val callback = connect(sensor)
        val data = characteristic(DATA_UUID)
        `when`(data.value).thenReturn(packet())
        val samples = recordSamples()

        withAndroidClock {
            callback.onCharacteristicChanged(sensor.gatt, data)
        }
        runCurrent()

        assertEquals(listOf(expectedSample(sensor.address)), samples)
    }

    @Test
    fun ignoresNotificationsWithWrongUuidOrPayloadLength() = runTest {
        val sensor = sensor()
        val callback = connect(sensor)
        val data = characteristic(DATA_UUID)
        val rate = characteristic(RATE_UUID)
        val samples = recordSamples()

        withAndroidClock {
            callback.onCharacteristicChanged(sensor.gatt, rate, packet())
            callback.onCharacteristicChanged(sensor.gatt, data, packet().copyOf(17))
            callback.onCharacteristicChanged(sensor.gatt, data, packet().copyOf(19))
        }
        runCurrent()

        assertTrue(samples.isEmpty())
    }

    private fun assertConnectionCannotStart(expectedMessage: String) {
        val failure = assertThrows(IllegalStateException::class.java) { manager.connect(FIRST_ADDRESS) }

        assertEquals(expectedMessage, failure.message)
        verify(adapter, never()).getRemoteDevice(FIRST_ADDRESS)
        assertEquals(emptyMap<String, DeviceConnectionState>(), states())
        assertEquals(0, manager.deviceCount)
    }

    private fun sensor(address: String = FIRST_ADDRESS): Sensor {
        val device = mock(BluetoothDevice::class.java)
        val gatt = mock(BluetoothGatt::class.java)
        `when`(adapter.getRemoteDevice(address)).thenReturn(device)
        `when`(device.address).thenReturn(address)
        `when`(gatt.device).thenReturn(device)
        `when`(device.connectGatt(same(context), eq(false), any(BluetoothGattCallback::class.java))).thenReturn(gatt)
        return Sensor(address, device, gatt)
    }

    private fun connect(sensor: Sensor): BluetoothGattCallback {
        manager.connect(sensor.address)
        val callback = ArgumentCaptor.forClass(BluetoothGattCallback::class.java)
        verify(sensor.device).connectGatt(same(context), eq(false), callback.capture())
        return callback.value
    }

    private fun service(gatt: BluetoothGatt): BluetoothGattService {
        val service = mock(BluetoothGattService::class.java)
        `when`(gatt.getService(manager.SERVICE_UUID)).thenReturn(service)
        return service
    }

    private fun characteristic(uuid: UUID): BluetoothGattCharacteristic {
        val characteristic = mock(BluetoothGattCharacteristic::class.java)
        `when`(characteristic.uuid).thenReturn(uuid)
        return characteristic
    }

    private fun verifyNoNotifications(gatt: BluetoothGatt) {
        verify(gatt, never()).setCharacteristicNotification(any(BluetoothGattCharacteristic::class.java), anyBoolean())
        verify(gatt, never()).writeDescriptor(any(BluetoothGattDescriptor::class.java))
    }

    private fun TestScope.recordSamples(): List<ImuData> {
        val samples = mutableListOf<ImuData>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            manager.imuDataFlow.collect { samples.add(it) }
        }
        return samples
    }

    private fun withAndroidClock(test: () -> Unit) {
        mockStatic(SystemClock::class.java).use { clock ->
            clock.`when`<Long> { SystemClock.elapsedRealtimeNanos() }.thenReturn(12_345_678_901L)
            mockStatic(Log::class.java).use { test() }
        }
    }

    private fun states(): Map<String, DeviceConnectionState> = manager.connectionStatesFlow.replayCache.single()

    private data class Sensor(val address: String, val device: BluetoothDevice, val gatt: BluetoothGatt)

    private companion object {
        const val FIRST_ADDRESS = "00:11:22:33:44:55"
        const val SECOND_ADDRESS = "00:11:22:33:44:66"
        val DATA_UUID: UUID = UUID.fromString("7A200001-2A1B-4C3D-8E5F-123456789ABC")
        val RATE_UUID: UUID = UUID.fromString("7A200002-2A1B-4C3D-8E5F-123456789ABC")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        fun packet() = byteArrayOf(
            0x78, 0x56, 0x34, 0xF2.toByte(),
            0xC8.toByte(), 0xB4.toByte(),
            0x00, 0x80.toByte(), 0xFF.toByte(), 0x7F, 0xFE.toByte(), 0xFF.toByte(),
            0x34, 0x12, 0xCC.toByte(), 0xED.toByte(), 0x08, 0x01
        )

        fun expectedSample(deviceId: String) = ImuData(
            deviceId = deviceId,
            controllerTimestampUs = 0xF2345678L,
            receptionTimestampUs = 12_345_678L,
            refreshHz = 200,
            accelRangeRaw = 11,
            gyroRangeRaw = 4,
            accelX = Short.MIN_VALUE,
            accelY = Short.MAX_VALUE,
            accelZ = -2,
            gyroX = 0x1234,
            gyroY = -0x1234,
            gyroZ = 0x0108
        )
    }
}
