package com.example.zpi_android.data.ble

import com.example.zpi_android.ble.DeviceConnectionState
import com.example.zpi_android.ble.DeviceInfo
import com.example.zpi_android.data.ImuData
import kotlinx.coroutines.flow.SharedFlow

interface IBleSensorManager
{
    val availableDevicesFlow: SharedFlow<HashMap<String, DeviceInfo>>
    val connectionStatesFlow: SharedFlow<HashMap<String, DeviceConnectionState>>
    val imuDataFlow: SharedFlow<ImuData>

    fun startScanning()
    fun stopScanning()
    fun connect(deviceId: String)
    fun disconnect(deviceId: String)
    fun disconnectAll()
    fun setRefreshRate(deviceId: String, hz: Byte)
}
