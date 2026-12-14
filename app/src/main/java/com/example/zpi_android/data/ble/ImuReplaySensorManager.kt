package com.example.zpi_android.data.ble

import android.content.Context
import android.os.SystemClock
import com.example.zpi_android.data.ImuData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/** Debug E2E source. It replaces only the BLE boundary and feeds the regular analysis pipeline. */
class ImuReplaySensorManager(context: Context) : IBleSensorManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val available = MutableSharedFlow<HashMap<String, DeviceInfo>>(replay = 1)
    private val connections = MutableSharedFlow<HashMap<String, DeviceConnectionState>>(replay = 1)
    private val samples = MutableSharedFlow<ImuData>(extraBufferCapacity = 1024)
    private val scanning = MutableStateFlow(BleScanState())
    private val reads = MutableStateFlow(hashMapOf<String, Int>())
    private val rows = context.assets.open("imu_replay_e2e.csv").bufferedReader().useLines { lines ->
        lines.map { line -> line.split(',').map(String::toInt) }.toList()
    }

    override val availableDevicesFlow = available.asSharedFlow()
    override val connectionStatesFlow = connections.asSharedFlow()
    override val scanStateFlow = scanning
    override val imuDataFlow = samples.asSharedFlow()
    override val receivedReadsPerFrameFlow = reads

    init {
        require(rows.isNotEmpty() && rows.all { it.size == 6 })
        scope.launch {
            available.emit(hashMapOf(DEVICE_ID to DeviceInfo(DEVICE_ID, "GIMU replay")))
            connections.emit(hashMapOf(DEVICE_ID to DeviceConnectionState.DEVICE_STATE_CONNECTED))
            var sampleIndex = 0L
            while (true) {
                val values = rows[(sampleIndex % rows.size).toInt()]
                val timestamp = SystemClock.elapsedRealtimeNanos() / 1_000
                samples.emit(ImuData(
                    deviceId = DEVICE_ID,
                    controllerTimestampUs = timestamp,
                    receptionTimestampUs = timestamp,
                    refreshHz = 10,
                    accelRangeRaw = 1,
                    gyroRangeRaw = 1,
                    accelX = values[0].toShort(),
                    accelY = values[1].toShort(),
                    accelZ = values[2].toShort(),
                    gyroX = values[3].toShort(),
                    gyroY = values[4].toShort(),
                    gyroZ = values[5].toShort(),
                ))
                sampleIndex++
                delay(100)
            }
        }
    }

    override fun startScanning() { scanning.value = BleScanState(isScanning = true) }
    override fun stopScanning() { scanning.value = BleScanState() }
    override fun connect(deviceId: String) = Unit
    override fun disconnect(deviceId: String) = Unit
    override fun disconnectAll() = Unit
    override fun setReadsPerFrame(deviceId: String, readsPerFrame: Byte) = Unit

    companion object { const val DEVICE_ID = "GIMU-E2E-REPLAY" }
}
