package com.example.zpi_android


/*NOTE(bartek):
*caly ten plik jest napisany pod test BleSensorManager oraz IBleSensorManager
*/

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
import com.example.zpi_android.ble.DeviceConnectionState
import com.example.zpi_android.ui.common.AppNavigation
import com.example.zpi_android.ui.theme.ZpiandroidTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.Locale

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var bleManager: BleSensorManager? = null

    private val permissions = arrayOf(
        Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_CONNECT
    )

    // Ten test obsluguje maksymalnie dwa zapamietane kontrolery.
    // Po utracie lacznosci szukamy ponownie tych samych adresow BLE.
    private val knownDeviceIds = linkedSetOf<String>()
    private val currentStates = mutableMapOf<String, DeviceConnectionState>()
    private val stateChangedAtMs = mutableMapOf<String, Long>()
    private val lastPacketAtMs = mutableMapOf<String, Long>()
    private val reconnectJobs = mutableMapOf<String, Job>()
    private val rateTestJobs = mutableMapOf<String, Job>()
    private val lastReportedHz = mutableMapOf<String, Int>()
    private val rateWindows = mutableMapOf<String, RateWindow>()
    private var scanning = false
    private var shuttingDown = false

    private data class RateWindow(
        var startMs: Long,
        var packets: Int = 0
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasBlePermissions()) {
            startBleTest()
        } else {
            Log.e("BLE_TEST", "Brak uprawnien Bluetooth")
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

    // startScanning() w BleSensorManager resetuje liste znalezionych urzadzen.
    // Dlatego po rozlaczeniu zatrzymujemy i uruchamiamy skan ponownie:
    // Android otrzyma nowy event znalezienia urzadzenia, nawet jesli MAC
    // byl juz kiedys widziany.
    private fun restartScanning(manager: BleSensorManager, reason: String) {
        if (shuttingDown) return
        if (scanning) manager.stopScanning()
        scanning = true
        Log.d("BLE_RECONNECT", "Skanowanie BLE: $reason")
        manager.startScanning()
    }

    private fun stopScanning(manager: BleSensorManager) {
        if (!scanning) return
        manager.stopScanning()
        scanning = false
        Log.d("BLE_TEST", "Skanowanie zatrzymane: oba kontrolery polaczone")
    }

    private fun resetAfterDisconnect(id: String) {
        // Stary test Hz musi zostac przerwany: w przeciwnym razie jego kolejne
        // setRefreshRate() moglyby wykonac sie po ponownym polaczeniu.
        rateTestJobs.remove(id)?.cancel()
        lastReportedHz.remove(id)
        rateWindows.remove(id)
        lastPacketAtMs.remove(id)
    }

    private fun startBleTest() {
        if (bleManager != null) return

        val bluetoothManager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        if (bluetoothManager.adapter?.isEnabled != true) {
            Log.e("BLE_TEST", "Wlacz Bluetooth i uruchom aplikacje ponownie")
            return
        }

        val manager = BleSensorManager(applicationContext)
        bleManager = manager

        lifecycleScope.launch {
            manager.availableDevicesFlow.collect { devices ->
                if (shuttingDown) return@collect

                for (device in devices.values.toList()) {
                    val id = device.id
                    if (id !in knownDeviceIds) {
                        if (knownDeviceIds.size >= 2) continue
                        knownDeviceIds.add(id)
                        Log.d("BLE_TEST", "Nowy czujnik: ${device.name} ($id)")
                    }

                    val state = currentStates[id]
                    if (state == DeviceConnectionState.DEVICE_STATE_CONNECTED ||
                        state == DeviceConnectionState.DEVICE_STATE_CONNECTING ||
                        state == DeviceConnectionState.DEVICE_STATE_DISCONNECTING) {
                        continue
                    }

                    Log.d("BLE_RECONNECT", "$id: urzadzenie nadaje BLE; proba polaczenia")
                    manager.connect(id)
                }
            }
        }

        lifecycleScope.launch {
            manager.connectionStatesFlow.collect { states ->
                if (shuttingDown) return@collect

                // Przetwarzamy tylko ZMIANY stanu; SharedFlow przenosi cala mape.
                for ((id, state) in states.toMap()) {
                    if (currentStates[id] == state) continue
                    currentStates[id] = state
                    stateChangedAtMs[id] = SystemClock.elapsedRealtime()
                    Log.d("BLE_TEST", "$id: $state")

                    when (state) {
                        DeviceConnectionState.DEVICE_STATE_CONNECTED -> {
                            reconnectJobs.remove(id)?.cancel()
                            lastPacketAtMs.remove(id) // watchdog liczy czas od CONNECTED
                            Log.d("BLE_RECONNECT", "$id: polaczono; czekam na IMU")

                            if (knownDeviceIds.size == 2 && knownDeviceIds.all {
                                    currentStates[it] == DeviceConnectionState.DEVICE_STATE_CONNECTED
                                }) {
                                stopScanning(manager)
                            }
                        }

                        DeviceConnectionState.DEVICE_STATE_DISCONNECTED -> {
                            Log.w("BLE_RECONNECT", "$id: ROZLACZONO; ponawiam skanowanie")
                            resetAfterDisconnect(id)
                            reconnectJobs.remove(id)?.cancel()
                            reconnectJobs[id] = lifecycleScope.launch {
                                delay(1000L)
                                if (currentStates[id] == DeviceConnectionState.DEVICE_STATE_DISCONNECTED) {
                                    restartScanning(manager, "szukam ponownie $id")
                                }
                            }
                        }

                        DeviceConnectionState.DEVICE_STATE_CONNECTING -> {
                            reconnectJobs.remove(id)?.cancel()
                        }

                        DeviceConnectionState.DEVICE_STATE_DISCONNECTING -> Unit
                    }
                }
            }
        }

        lifecycleScope.launch {
            manager.imuDataFlow.collect { data ->
                if (shuttingDown) return@collect
                val id = data.deviceId
                val nowMs = SystemClock.elapsedRealtime()
                lastPacketAtMs[id] = nowMs

                // Po kazdym rozlaczeniu resetAfterDisconnect() usuwa zadanie,
                // dlatego po odzyskaniu IMU test 25 -> 50 -> 100 -> 10 Hz
                // uruchamia sie ponownie.
                if (rateTestJobs[id] == null) {
                    Log.d("BLE_RATE", "$id: pierwszy pakiet IMU; test Hz za 3 sekundy")
                    rateTestJobs[id] = lifecycleScope.launch {
                        delay(3000L)
                        for (hz in listOf(25, 50, 100, 10)) {
                            if (currentStates[id] != DeviceConnectionState.DEVICE_STATE_CONNECTED) {
                                return@launch
                            }
                            Log.d("BLE_RATE", "$id: WYSYLAM setRefreshRate($hz Hz)")
                            manager.setRefreshRate(id, hz.toByte())
                            delay(7000L)
                        }
                        Log.d("BLE_RATE", "$id: test czestotliwosci zakonczony")
                    }
                }

                val previousHz = lastReportedHz.put(id, data.refreshHz)
                if (previousHz != data.refreshHz) {
                    Log.d("BLE_RATE", "$id: CZUJNIK RAPORTUJE ${data.refreshHz} Hz")
                    rateWindows[id] = RateWindow(nowMs)
                }

                val window = rateWindows.getOrPut(id) { RateWindow(nowMs) }
                window.packets++
                val elapsedMs = nowMs - window.startMs
                if (elapsedMs >= 2000L) {
                    val receivedHz = (window.packets - 1).coerceAtLeast(0) * 1000.0 / elapsedMs
                    val formatted = String.format(Locale.US, "%.1f", receivedHz)
                    Log.d(
                        "BLE_RATE",
                        "$id: deklarowane=${data.refreshHz} Hz; " +
                                "odebrane~=$formatted pakietow/s; " +
                                "IMU a=(${data.accelX},${data.accelY},${data.accelZ}) " +
                                "g=(${data.gyroX},${data.gyroY},${data.gyroZ})"
                    )
                    window.startMs = nowMs
                    window.packets = 0
                }
            }
        }

        // Dodatkowa ochrona: jesli GATT twierdzi, ze jest polaczony,
        // ale przez 8 s nie ma danych, wymuszamy rozlaczenie.
        // Jesli nawiazywanie polaczenia trwa > 15 s, tez je przerywamy.
        // W obu przypadkach callback DISCONNECTED ponownie uruchomi skan.
        lifecycleScope.launch {
            while (true) {
                delay(2000L)
                if (shuttingDown) break
                val nowMs = SystemClock.elapsedRealtime()

                for (id in knownDeviceIds.toList()) {
                    val state = currentStates[id]
                    val since = stateChangedAtMs[id] ?: nowMs
                    when (state) {
                        DeviceConnectionState.DEVICE_STATE_CONNECTED -> {
                            val lastActivity = lastPacketAtMs[id] ?: since
                            if (nowMs - lastActivity > 8000L) {
                                Log.w("BLE_RECONNECT", "$id: brak pakietow IMU przez 8 s; rozlaczam GATT")
                                // Zapobiega wielokrotnemu disconnect() zanim dotrze callback.
                                stateChangedAtMs[id] = nowMs
                                lastPacketAtMs[id] = nowMs
                                manager.disconnect(id)
                            }
                        }
                        DeviceConnectionState.DEVICE_STATE_CONNECTING -> {
                            if (nowMs - since > 15000L) {
                                Log.w("BLE_RECONNECT", "$id: timeout CONNECTING (15 s); przerywam")
                                stateChangedAtMs[id] = nowMs
                                manager.disconnect(id)
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }

        restartScanning(manager, "start testu")
    }

    override fun onDestroy() {
        shuttingDown = true
        reconnectJobs.values.forEach { it.cancel() }
        rateTestJobs.values.forEach { it.cancel() }
        bleManager?.let { manager ->
            if (scanning) manager.stopScanning()
            manager.disconnectAll()
        }
        super.onDestroy()
    }
}
