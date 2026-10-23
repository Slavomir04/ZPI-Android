package com.example.zpi_android.ui.deviceconnection

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class AvailableDevice(
    val id: String,
    val name: String,
    val type: DeviceType,
    val battery: Int,
    val signal: String,
)

enum class DeviceType { IMU, EMG }

data class DeviceConnectionUiState(
    val availableDevices: List<AvailableDevice> = emptyList(),
    val connectedDevices: List<AvailableDevice> = emptyList(),
    val isScanning: Boolean = false,
    val hasScanned: Boolean = false,
    val pairingName: String = "",
)

@HiltViewModel
class DeviceConnectionViewModel @Inject constructor() : ViewModel() {
    private val _uiState = MutableStateFlow(DeviceConnectionUiState())
    val uiState: StateFlow<DeviceConnectionUiState> = _uiState.asStateFlow()

    // Bluetooth discovery will provide this list. Do not insert demonstration devices here.
    fun startScan() {
        _uiState.update { it.copy(isScanning = true, hasScanned = true) }
        // This is the integration point for a Bluetooth scanner callback.
        _uiState.update { it.copy(isScanning = false) }
    }

    fun onPairingNameChange(name: String) { _uiState.update { it.copy(pairingName = name) } }

    // Integration point for the Bluetooth connection layer.
    fun connectToDevice(device: AvailableDevice, customName: String) {
        val connected = device.copy(name = customName.ifBlank { device.name })
        _uiState.update { state ->
            state.copy(
                availableDevices = state.availableDevices - device,
                connectedDevices = state.connectedDevices + connected,
                pairingName = "",
            )
        }
    }

    fun disconnectDevice(device: AvailableDevice) {
        _uiState.update { state ->
            state.copy(
                availableDevices = state.availableDevices + device.copy(name = device.name),
                connectedDevices = state.connectedDevices - device,
            )
        }
    }
}
