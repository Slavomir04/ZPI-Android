package com.example.zpi_android.data.ble

import kotlinx.coroutines.flow.StateFlow

/** Stan modułu Bluetooth w telefonie. */
enum class BluetoothAvailability {
    /** Telefon nie ma Bluetooth Low Energy (np. część emulatorów). */
    UNSUPPORTED,
    OFF,
    TURNING_ON,
    ON,
    TURNING_OFF,
}

/** Obserwuje, czy Bluetooth jest włączony i czy aplikacja ma uprawnienia – bez tego BleSensorManager nie zadziała. */
interface IBluetoothStateMonitor {
    /** Bieżący stan Bluetooth w telefonie. */
    val availability: StateFlow<BluetoothAvailability>

    /** Czy przyznano BLUETOOTH_SCAN i BLUETOOTH_CONNECT. */
    fun hasPermissions(): Boolean

    /** Ponowny odczyt stanu, np. po powrocie z ustawień albo po przyznaniu uprawnień. */
    fun refresh()
}
