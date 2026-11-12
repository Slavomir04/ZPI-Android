package com.example.zpi_android

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.example.zpi_android.ble.BleSensorManager
import com.example.zpi_android.ui.common.AppNavigation
import com.example.zpi_android.ui.theme.ZpiandroidTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var bleManager: BleSensorManager? = null

    private val permissions = arrayOf(
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_CONNECT
    )

    // Wszystkie mapy/sets ponizej sa uzywane z collectorow lifecycleScope
    // dzialajacych na glownym watku.
    private val readsTestsStarted = mutableSetOf<String>()
    private val lastReportedReads = mutableMapOf<String, Int>()
    private val readWindows = mutableMapOf<String, ReadWindow>()

    private data class ReadWindow(
        var startMs: Long,
        var samples: Int = 0
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasBlePermissions()) {
            startBleTest()
        } else {
            Log.e("BLE_TEST", "Brak uprawnien BLE")
        }
    }

    private fun hasBlePermissions(): Boolean = permissions.all {
        checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            ZpiandroidTheme {
                AppNavigation()
            }
        }

        if (hasBlePermissions()) {
            startBleTest()
        } else {
            permissionLauncher.launch(permissions)
        }
    }

    private fun startBleTest() {
        if (bleManager != null) return

        val bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        if (bluetoothManager.adapter?.isEnabled != true) {
            Log.e("BLE_TEST", "Wlacz Bluetooth w telefonie i uruchom aplikacje ponownie")
            return
        }

        val manager = BleSensorManager(applicationContext)
        bleManager = manager
        val connectionAttempts = mutableSetOf<String>()

        lifecycleScope.launch {
            manager.availableDevicesFlow.collect { devices ->
                for (device in devices.values) {
                    if (connectionAttempts.size >= 2) break
                    if (connectionAttempts.add(device.id)) {
                        Log.d("BLE_TEST", "Znaleziono ${device.name}: ${device.id}")
                        manager.connect(device.id)
                    }
                }
                if (connectionAttempts.size >= 2) manager.stopScanning()
            }
        }

        lifecycleScope.launch {
            manager.connectionStatesFlow.collect { states ->
                for ((address, state) in states) {
                    Log.d("BLE_TEST", "$address: $state")
                }
            }
        }

        lifecycleScope.launch {
            manager.imuDataFlow.collect { data ->
                val id = data.deviceId
                val nowMs = SystemClock.elapsedRealtime()

                // Pierwszy pakiet oznacza, ze usluga GATT jest juz odkryta,
                // notifications dzialaja i mozna probowac pisac do READS_PER_FRAME_UUID.
                if (readsTestsStarted.add(id)) {
                    Log.d("BLE_TEST", "$id: pierwszy pomiar, test readsPerFrame wystartuje za 3 s")
                    lifecycleScope.launch {
                        delay(3000L)
                        for (reads in listOf(1, 3, 6, 10, 13)) {
                            Log.d("BLE_TEST", "$id: USTAWIAM readsPerFrame=$reads")
                            manager.setReadsPerFrame(id, reads.toByte())
                            delay(7000L)
                        }
                        Log.d("BLE_TEST", "$id: test readsPerFrame zakonczony")
                    }
                }

                val receivedReads = manager.receivedReadsPerFrameFlow.value[id] ?: 1
                val previousReads = lastReportedReads.put(id, receivedReads)
                if (previousReads != receivedReads) {
                    Log.d("BLE_TEST", "$id: ODEBRANO BLE frame z readsPerFrame=$receivedReads")
                    readWindows[id] = ReadWindow(nowMs)
                }

                val window = readWindows.getOrPut(id) { ReadWindow(nowMs) }
                window.samples++
                val elapsedMs = nowMs - window.startMs

                if (elapsedMs >= 2000L) {
                    // imuDataFlow emituje jeden ImuData na probe, nie jeden na ramke BLE.
                    val samplesPerSecond = window.samples * 1000.0 / elapsedMs
                    val estimatedFramesPerSecond = samplesPerSecond / receivedReads
                    Log.d(
                        "BLE_TEST",
                        "$id: readsPerFrame=$receivedReads; " +
                            "odebrano~=${String.format(Locale.US, "%.1f", samplesPerSecond)} probek/s; " +
                            "ramki BLE~=${String.format(Locale.US, "%.1f", estimatedFramesPerSecond)}/s; " +
                            "IMU a=(${data.accelX},${data.accelY},${data.accelZ}) " +
                            "g=(${data.gyroX},${data.gyroY},${data.gyroZ})"
                    )
                    window.startMs = nowMs
                    window.samples = 0
                }
            }
        }

        Log.d("BLE_TEST", "Rozpoczynam skanowanie")
        manager.startScanning()
    }

    override fun onDestroy() {
        bleManager?.stopScanning()
        bleManager?.disconnectAll()
        super.onDestroy()
    }
}
