package com.example.zpi_android.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.example.zpi_android.ui.deviceconnection.*
import org.junit.Assert.*
import org.junit.Test

class DeviceScreenTest : ScreenTest() {
    @Test fun permissionDenialSettingsBluetoothAndUnsupportedDevice() {
        val state = mutableStateOf(DeviceConnectionUiState())
        val calls = mutableListOf<String>()
        content { DeviceConnectionScreen(state.value, {}, { calls += "scan" }, { calls += "permission" },
            { calls += "settings" }, { calls += "bluetooth" }, { calls += "guide" }) }
        click("Zezwól")
        compose.runOnIdle { state.value = state.value.copy(permission = PermissionStatus.DENIED) }
        text("Potrzebny dostęp do urządzeń w pobliżu").assertExists()
        compose.runOnIdle { state.value = state.value.copy(permission = PermissionStatus.PERMANENTLY_DENIED) }
        click("Otwórz ustawienia")
        compose.runOnIdle { state.value = state.value.copy(permission = PermissionStatus.GRANTED) }
        click("Włącz Bluetooth")
        click("Skanuj urządzenia")
        click("Jak założyć moduł – instrukcja montażu")
        compose.runOnIdle { assertEquals(listOf("permission", "settings", "bluetooth", "scan", "guide"), calls)
            state.value = state.value.copy(bluetooth = BluetoothAvailability.UNSUPPORTED) }
        reveal("Bluetooth niedostępny").assertIsDisplayed()
        text("Skanuj urządzenia").assertDoesNotExist()
    }

    @Test fun scanningConnectionLossRetryAndDisconnectActions() {
        val device = GimuDeviceUi("a", "Moduł A", "…AA", DeviceStatus.CONNECTED, StreamStats(60, 120, 10))
        val state = mutableStateOf(DeviceConnectionUiState(bluetooth = BluetoothAvailability.ON,
            permission = PermissionStatus.GRANTED, activeDevices = listOf(device)))
        val actions = mutableListOf<DeviceConnectionAction>()
        content { DeviceConnectionScreen(state.value, { actions += it }, {}, {}, {}, {}, {}) }
        text("Aktywny · 60 ramek/s · 120 próbek/s").assertExists()
        click("Rozłącz")
        compose.runOnIdle { state.value = state.value.copy(activeDevices = listOf(device.copy(status = DeviceStatus.LOST))) }
        click("Połącz ponownie")
        click("Usuń")
        compose.runOnIdle { state.value = state.value.copy(activeDevices = listOf(device.copy(status = DeviceStatus.CONNECTING))) }
        click("Anuluj")
        compose.runOnIdle { state.value = state.value.copy(activeDevices = emptyList(), isScanning = true) }
        click("Wyszukiwanie… Zatrzymaj")
        reveal("Szukam modułów…").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(isScanning = false, hasScanned = true) }
        reveal("Nie wykryto modułów").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(foundDevices = listOf(device.copy(status = DeviceStatus.FAILED, failureReason = "Brak odpowiedzi"))) }
        click("Spróbuj ponownie")
        compose.runOnIdle { assertEquals(listOf(DeviceConnectionAction.Disconnect("a"), DeviceConnectionAction.Connect("a"),
            DeviceConnectionAction.DismissLost("a"), DeviceConnectionAction.Disconnect("a"), DeviceConnectionAction.StopScan,
            DeviceConnectionAction.Connect("a")), actions) }
    }

    @Test fun moduleLimitDisablesConnectionAndStaleDataIsVisible() {
        val device = GimuDeviceUi("a", "Moduł A", "…AA", DeviceStatus.CONNECTED, StreamStats(0, 0, 5000))
        val state = mutableStateOf(DeviceConnectionUiState(bluetooth = BluetoothAvailability.ON, permission = PermissionStatus.GRANTED,
            activeDevices = listOf(device, device.copy(id = "b", name = "Moduł B", stream = null)),
            foundDevices = listOf(device.copy(id = "c", name = "Moduł C", status = DeviceStatus.AVAILABLE))))
        content { DeviceConnectionScreen(state.value, {}, {}, {}, {}, {}, {}) }
        text("Połączony · brak danych od 5 s").assertExists()
        text("Połączony · czekam na dane…").assertExists()
        reveal("Połącz").assertIsNotEnabled()
        compose.runOnIdle { state.value = state.value.copy(activeDevices = listOf(device.copy(status = DeviceStatus.DISCONNECTING))) }
        text("Rozłączanie…").assertExists()
    }
}
