package com.example.zpi_android.data.ble

import com.example.zpi_android.data.ImuData
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Boundary between Bluetooth hardware and the application.
 * Device discovery and connection maps contain the latest known state; [imuDataFlow] emits raw
 * samples for the analysis pipeline. Implementations may use a physical sensor or a debug replay.
 */
interface IBleSensorManager
{
    /** Discovered devices keyed by Bluetooth address or source identifier. */
    val availableDevicesFlow: SharedFlow<HashMap<String, DeviceInfo>>
    /** Connection state for each device, including devices that have disconnected. */
    val connectionStatesFlow: SharedFlow<HashMap<String, DeviceConnectionState>>
    val scanStateFlow: StateFlow<BleScanState>
    /** Raw IMU samples with device identity and timestamps, before analysis. */
    val imuDataFlow: SharedFlow<ImuData>
    val receivedReadsPerFrameFlow: StateFlow<HashMap<String, Int>>

    /** Starts a scan for modules advertising the GIMU service. */
    fun startScanning()
    fun stopScanning()
    /** Opens the connection and enables notifications for [deviceId]. */
    fun connect(deviceId: String)
    fun disconnect(deviceId: String)
    fun disconnectAll()
    fun setReadsPerFrame(deviceId: String, readsPerFrame: Byte)
}

enum class DeviceConnectionState
{
    DEVICE_STATE_CONNECTED,
    DEVICE_STATE_CONNECTING,
    DEVICE_STATE_DISCONNECTED,
    DEVICE_STATE_DISCONNECTING,
}

data class DeviceInfo(
    val id: String,
    val name: String? = null
)
data class BleScanState(val isScanning: Boolean = false, val errorCode: Int? = null)
