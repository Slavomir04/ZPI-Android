package com.example.zpi_android.data.ble

import com.example.zpi_android.data.ImuData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface IBleSensorManager
{
    val availableDevicesFlow: SharedFlow<HashMap<String, DeviceInfo>>
    val connectionStatesFlow: SharedFlow<HashMap<String, DeviceConnectionState>>
    val scanStateFlow: StateFlow<BleScanState>
    val imuDataFlow: SharedFlow<ImuData>
    val receivedReadsPerFrameFlow: StateFlow<HashMap<String, Int>>

    /** Time between connection events with every connected module in ms, as Android last reported it; for diagnostics. */
    val connectionIntervalsMsFlow: StateFlow<Map<String, Double>>
        get() = NO_CONNECTION_INTERVALS

    fun startScanning()
    fun stopScanning()
    fun connect(deviceId: String)
    fun disconnect(deviceId: String)
    fun disconnectAll()
    fun setReadsPerFrame(deviceId: String, readsPerFrame: Byte)
}

private val NO_CONNECTION_INTERVALS: StateFlow<Map<String, Double>> = MutableStateFlow(emptyMap())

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
