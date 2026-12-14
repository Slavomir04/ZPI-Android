package com.example.zpi_android.ui.deviceconnection

import android.os.SystemClock
import com.example.zpi_android.data.ble.BleScanState
import com.example.zpi_android.data.ble.DeviceInfo
import com.example.zpi_android.data.ble.DeviceConnectionState.*
import com.example.zpi_android.ui.deviceconnection.DeviceConnectionAction.*
import com.example.zpi_android.ui.testing.*
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceConnectionViewModelTest {
    @get:Rule val main = ViewModelTestRule()
    private val fixtures = FrontendFixtures()

    private fun test(block: suspend TestScope.() -> Unit) = runTest {
        try { block() } finally { main.clear() }
    }

    @Before fun clock() {
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } answers { main.dispatcher.scheduler.currentTime }
    }
    @After fun resetClock() = unmockkStatic(SystemClock::class)
    private fun model(ready: Boolean = true) = main.keep(DeviceConnectionViewModel(fixtures.sensors)).also {
        if (ready) {
            it.onAction(PermissionsChecked(true))
            it.onAction(BluetoothChecked(BluetoothAvailability.ON))
        }
    }

    @Test fun requiresPermissionsAndBluetoothBeforeScanOrConnect() = test {
        val vm = model(false)
        vm.onAction(StartScan)
        assertTrue(vm.uiState.value.message!!.isError)
        vm.onAction(PermissionsResult(false, true))
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, vm.uiState.value.permission)
        vm.onAction(PermissionsChecked(false))
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, vm.uiState.value.permission)
        vm.onAction(PermissionsResult(false, false))
        assertEquals(PermissionStatus.DENIED, vm.uiState.value.permission)
        vm.onAction(PermissionsChecked(true))
        vm.onAction(Connect("a"))
        vm.onAction(BluetoothChecked(BluetoothAvailability.UNSUPPORTED))
        vm.onAction(StartScan)
        assertTrue(vm.uiState.value.message!!.text.contains("nie obsługuje"))
        vm.onAction(PermissionsChecked(false))
        assertEquals(PermissionStatus.NOT_REQUESTED, vm.uiState.value.permission)
        vm.onAction(DismissMessage)
        assertNull(vm.uiState.value.message)
        verify(exactly = 0) { fixtures.sensors.startScanning(); fixtures.sensors.connect(any()) }
    }

    @Test fun scanStopsAfterFifteenSecondsAndCanBeStoppedManually() = test {
        val vm = model()
        runCurrent()
        vm.onAction(StartScan)
        runCurrent()
        assertTrue(vm.uiState.value.isScanning)
        assertTrue(vm.uiState.value.hasScanned)
        advanceTimeBy(15_000)
        runCurrent()
        assertFalse(vm.uiState.value.isScanning)
        verify(exactly = 1) { fixtures.sensors.stopScanning() }
        vm.onAction(StartScan)
        vm.onAction(StopScan)
        vm.onAction(StopScan)
        verify(exactly = 2) { fixtures.sensors.stopScanning() }
    }

    @Test fun scanFailureIsReportedButAlreadyStartedIsIgnored() = test {
        fixtures.scanState.value = BleScanState(errorCode = 3)
        val vm = model()
        runCurrent()
        assertNull(vm.uiState.value.message)
        vm.onAction(StartScan)
        fixtures.scanState.value = BleScanState(errorCode = 1)
        runCurrent()
        assertTrue(vm.uiState.value.isScanning)
        fixtures.scanState.value = BleScanState(errorCode = 6)
        runCurrent()
        assertFalse(vm.uiState.value.isScanning)
        assertTrue(vm.uiState.value.message!!.text.contains("30 s"))
    }

    @Test fun revokedPermissionAndDisabledAdapterProduceRecoverableErrors() = test {
        val vm = model()
        every { fixtures.sensors.startScanning() } throws SecurityException()
        vm.onAction(StartScan)
        assertEquals(PermissionStatus.NOT_REQUESTED, vm.uiState.value.permission)
        vm.onAction(PermissionsChecked(true))
        every { fixtures.sensors.startScanning() } throws IllegalStateException()
        vm.onAction(StartScan)
        assertEquals(BluetoothAvailability.OFF, vm.uiState.value.bluetooth)
        assertFalse(vm.uiState.value.isScanning)
    }

    @Test fun showsNamedDevicesAndPreservesLostConnectionUntilDismissed() = test {
        fixtures.availableDevices.value = hashMapOf("AA:BB" to DeviceInfo("AA:BB", "Moduł A"))
        val vm = model()
        runCurrent()
        assertEquals("…AA:BB", vm.uiState.value.foundDevices.single().shortId)
        vm.onAction(StartScan)
        vm.onAction(Connect("AA:BB"))
        assertFalse(vm.uiState.value.isScanning)
        fixtures.connections.value = hashMapOf("AA:BB" to DEVICE_STATE_CONNECTED)
        runCurrent()
        assertEquals(1, vm.uiState.value.connectedCount)
        assertFalse(vm.uiState.value.message!!.isError)
        fixtures.availableDevices.value = hashMapOf()
        fixtures.connections.value = hashMapOf("AA:BB" to DEVICE_STATE_DISCONNECTED)
        runCurrent()
        assertEquals(DeviceStatus.LOST, vm.uiState.value.activeDevices.single().status)
        assertEquals("Moduł A", vm.uiState.value.activeDevices.single().name)
        vm.onAction(DismissLost("AA:BB"))
        assertTrue(vm.uiState.value.activeDevices.isEmpty())
        assertTrue(vm.uiState.value.foundDevices.isEmpty())
    }

    @Test fun requestedDisconnectDoesNotProduceLostConnectionWarning() = test {
        fixtures.connections.value = hashMapOf("a" to DEVICE_STATE_CONNECTED)
        val vm = model()
        runCurrent()
        assertNull(vm.uiState.value.message)
        vm.onAction(Disconnect("a"))
        fixtures.connections.value = hashMapOf("a" to DEVICE_STATE_DISCONNECTED)
        runCurrent()
        assertTrue(vm.uiState.value.activeDevices.isEmpty())
        assertNull(vm.uiState.value.message)
        verify(exactly = 1) { fixtures.sensors.disconnect("a") }
    }

    @Test fun preventsDuplicateConnectionsAndMoreThanTwoModules() = test {
        fixtures.connections.value = hashMapOf("a" to DEVICE_STATE_CONNECTED, "b" to DEVICE_STATE_CONNECTING)
        val vm = model()
        runCurrent()
        vm.onAction(Connect("a"))
        vm.onAction(Connect("b"))
        vm.onAction(Connect("c"))
        assertFalse(vm.uiState.value.canConnectMore)
        assertTrue(vm.uiState.value.message!!.text.contains("maksymalnie 2"))
        verify(exactly = 0) { fixtures.sensors.connect(any()) }
    }

    @Test fun connectionTimeoutDisconnectsAndAllowsRetry() = test {
        fixtures.availableDevices.value = hashMapOf("a" to DeviceInfo("a", null))
        val vm = model()
        runCurrent()
        vm.onAction(Connect("a"))
        advanceTimeBy(21_000)
        runCurrent()
        verify(exactly = 1) { fixtures.sensors.disconnect("a") }
        assertEquals(DeviceStatus.FAILED, vm.uiState.value.foundDevices.single().status)
        assertEquals("Brak odpowiedzi modułu", vm.uiState.value.foundDevices.single().failureReason)
        vm.onAction(Connect("a"))
        assertEquals(DeviceStatus.CONNECTING, vm.uiState.value.activeDevices.single().status)
        verify(exactly = 2) { fixtures.sensors.connect("a") }
    }

    @Test fun failedConnectionIsDistinguishedFromLostConnection() = test {
        fixtures.availableDevices.value = hashMapOf("a" to DeviceInfo("a", "A"))
        val vm = model()
        runCurrent()
        vm.onAction(Connect("a"))
        fixtures.connections.value = hashMapOf("a" to DEVICE_STATE_CONNECTING)
        runCurrent()
        fixtures.connections.value = hashMapOf("a" to DEVICE_STATE_DISCONNECTED)
        runCurrent()
        assertEquals(DeviceStatus.FAILED, vm.uiState.value.foundDevices.single().status)
        assertTrue(vm.uiState.value.message!!.isError)
        every { fixtures.sensors.connect("a") } throws SecurityException()
        vm.onAction(Connect("a"))
        assertEquals(PermissionStatus.NOT_REQUESTED, vm.uiState.value.permission)
    }
}
