package com.example.zpi_android.data

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface IDeviceManager {

    val connectionStates: StateFlow<Map<String, DeviceConnectionState>>

    val imuData: SharedFlow<ImuData>

    val actions: SharedFlow<DeviceAction>

    suspend fun getAvailableDevices(): List<DeviceInfo>

    suspend fun connect(deviceId: String)

    suspend fun disconnect(deviceId: String)

    suspend fun sendCommand(deviceId: String, command: DeviceCommand)
}

data class DeviceInfo(
    val id: String,
    val name: String? = null,
)

enum class DeviceConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
}

sealed interface DeviceAction {
    val deviceId: String
    val deviceTimestampMicros: Long

    data class ButtonStateChanged(
        override val deviceId: String,
        override val deviceTimestampMicros: Long,
        val isPressed: Boolean,
    ) : DeviceAction

}

sealed interface DeviceCommand {
    data object Start : DeviceCommand
    data object Stop : DeviceCommand
    data object Reset : DeviceCommand
}
