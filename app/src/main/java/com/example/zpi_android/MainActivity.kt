package com.example.zpi_android

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.TextView
import com.example.zpi_android.ble.BleSensorManager
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.IBleSensorManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tymczasowa aktywnosc do testow integracyjnych IBleSensorManager z prawdziwym GIMU.
 * Uruchom aplikacje na telefonie z wlaczonym Bluetooth, a w Logcat filtruj: tag:BLE_TEST
 * Szczegolowe pakiety z BleSensorManager: tag:BLE_IMU; negocjacja MTU: tag:BLE_MTU.
 */
@SuppressLint("MissingPermission")
class MainActivity : Activity() {

    companion object {
        private const val TAG = "BLE_TEST"
        private const val FRAME_TAG = "BLE_FRAME"
        private const val PERMISSION_REQUEST = 1201
        private const val DEVICE_NAME = "GIMU Device"
    }

    private lateinit var ble: IBleSensorManager
    private lateinit var statusText: TextView
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var testJob: Job? = null
    private var started = false
    private var passed = 0
    private var failed = 0
    private var sampleCount = 0L
    private var lastSampleLogMs = 0L
    private var previousRates = emptyMap<String, Int>()

    // Kazda notyfikacja BLE jest rozpakowywana przez BleSensorManager na pojedyncze
    // obiekty ImuData. Po interpolacji controllerTimestampUs jest inny dla kazdej probki,
    // natomiast receptionTimestampUs jest wspolny dla wszystkich probek tej samej notyfikacji.
    private data class ReceivedFrame(
        val deviceId: String,
        val controllerTimestampUs: Long,
        val receptionTimestampUs: Long,
        val samples: MutableList<ImuData> = mutableListOf()
    )

    private val pendingFrames = mutableMapOf<String, ReceivedFrame>()
    private var framesLogged = 0L

    private fun collectSampleIntoFrame(data: ImuData) {
        val current = pendingFrames[data.deviceId]
        if (current != null &&
            current.receptionTimestampUs != data.receptionTimestampUs) {
            printFullFrame(current)
            pendingFrames.remove(data.deviceId)
        }

        val frame = pendingFrames.getOrPut(data.deviceId) {
            ReceivedFrame(
                deviceId = data.deviceId,
                controllerTimestampUs = data.controllerTimestampUs,
                receptionTimestampUs = data.receptionTimestampUs
            )
        }
        frame.samples.add(data)
    }

    private fun printFullFrame(frame: ReceivedFrame) {
        if (frame.samples.isEmpty()) return
        framesLogged++
        val count = frame.samples.size
        val message = buildString {
            append("FRAME #").append(framesLogged)
            append(" | device=").append(frame.deviceId)
            append(" | MCU pierwszej probki=").append(frame.controllerTimestampUs).append("us")
            append(" | RX=").append(frame.receptionTimestampUs).append("us")
            append(" | ODEBRANE PROBKI=").append(count).append('\n')

            frame.samples.forEachIndexed { index, sample ->
                append("  [").append(index + 1).append('/').append(count).append("] ")
                append("accel=(")
                append(sample.accelX).append(", ")
                append(sample.accelY).append(", ")
                append(sample.accelZ).append(") ")
                append("gyro=(")
                append(sample.gyroX).append(", ")
                append(sample.gyroY).append(", ")
                append(sample.gyroZ).append(") ")
                append("ranges=(acc:").append(sample.accelRangeRaw)
                append(", gyro:").append(sample.gyroRangeRaw).append(')')
                append(" MCU=").append(sample.controllerTimestampUs).append("us")
                append('\n')
            }
        }
        Log.d(FRAME_TAG, message)
    }

    private fun flushPendingFrames() {
        pendingFrames.values.toList().forEach(::printFullFrame)
        pendingFrames.clear()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        statusText = TextView(this).apply {
            textSize = 17f
            setPadding(32, 48, 32, 32)
            text = "Test BLE: wyniki w BLE_TEST, pelne ramki w BLE_FRAME"
        }
        setContentView(statusText)

        ble = BleSensorManager(applicationContext)
        observeAllFlows() // Kolektory uruchamiamy PRZED skanowaniem.
        requestPermissionsAndStart()
    }

    private fun log(message: String) {
        Log.d(TAG, message)
        statusText.text = "Test BLE\n\n$message\n\nLogcat: tag:BLE_FRAME (wszystkie probki)"
    }

    private fun result(name: String, ok: Boolean, details: String = "") {
        if (ok) passed++ else failed++
        val message = "${if (ok) "PASS" else "FAIL"} [$name] $details"
        if (ok) Log.i(TAG, message) else Log.e(TAG, message)
        statusText.text = "$message\n\nPASS: $passed   FAIL: $failed\nLogcat: tag:BLE_FRAME"
    }

    private fun observeAllFlows() {
        scope.launch {
            ble.scanStateFlow.collect { state ->
                Log.d(TAG, "scanStateFlow: isScanning=${state.isScanning}, errorCode=${state.errorCode}")
            }
        }
        scope.launch {
            ble.availableDevicesFlow.collect { devices ->
                Log.d(TAG, "availableDevicesFlow: ${devices.size} znalezionych")
                devices.values.forEach { device ->
                    Log.d(TAG, "  urzadzenie: name=${device.name}, id=${device.id}")
                }
            }
        }
        scope.launch {
            ble.connectionStatesFlow.collect { states ->
                Log.d(TAG, "connectionStatesFlow: $states")
            }
        }
        scope.launch {
            ble.receivedReadsPerFrameFlow.collect { rates ->
                if (rates != previousRates) {
                    Log.d(TAG, "receivedReadsPerFrameFlow: $rates")
                    previousRates = HashMap(rates)
                }
            }
        }
        scope.launch {
            ble.imuDataFlow.collect { data ->
                collectSampleIntoFrame(data)
                sampleCount++
                val now = SystemClock.elapsedRealtime()
                // Nie spamujemy Logcata tysiacami probek na sekunde.
                if (sampleCount == 1L || now - lastSampleLogMs >= 1000L) {
                    lastSampleLogMs = now
                    Log.d(
                        TAG,
                        "imuDataFlow: sample=$sampleCount device=${data.deviceId} " +
                                "MCU=${data.controllerTimestampUs}us " +
                                "RX=${data.receptionTimestampUs}us " +
                                "accel=(${data.accelX}, ${data.accelY}, ${data.accelZ}) " +
                                "gyro=(${data.gyroX}, ${data.gyroY}, ${data.gyroZ}) " +
                                "ranges=(acc:${data.accelRangeRaw}, gyro:${data.gyroRangeRaw}), " +
                                "refreshHz=${data.refreshHz}"
                    )
                }
            }
        }
    }

    private fun requiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        else -> emptyArray()
    }

    private fun requestPermissionsAndStart() {
        val missing = requiredPermissions().filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            log("Prosba o uprawnienia: $missing")
            requestPermissions(missing.toTypedArray(), PERMISSION_REQUEST)
        } else {
            startTests()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != PERMISSION_REQUEST) return

        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            startTests()
        } else {
            result("uprawnienia BLE", false, "Nadaj uprawnienia aplikacji i uruchom ponownie")
        }
    }

    private fun startTests() {
        if (started) return
        started = true

        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter?.isEnabled != true) {
            result("Bluetooth", false, "Wlacz Bluetooth w telefonie i uruchom aplikacje ponownie")
            return
        }

        testJob = scope.launch {
            try {
                runIntegrationTest()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "Przerwany test: ${error.message}", error)
                result("wykonanie testu", false, error.toString())
            } finally {
                // Przy bledzie lub zniszczeniu Activity nie zostawiamy aktywnego skanowania.
                try { ble.stopScanning() } catch (_: Exception) {}
                try { ble.disconnectAll() } catch (_: Exception) {}
                flushPendingFrames()
                Log.i(TAG, "KONIEC TESTOW: PASS=$passed, FAIL=$failed, probki IMU=$sampleCount")
            }
        }
    }

    private suspend fun waitForConnection(id: String, state: DeviceConnectionState): Boolean =
        withTimeoutOrNull(12_000L) {
            ble.connectionStatesFlow.first { it[id] == state }
        } != null

    private suspend fun waitForRate(id: String, rate: Int, timeoutMs: Long = 6_000L): Boolean =
        withTimeoutOrNull(timeoutMs) {
            ble.receivedReadsPerFrameFlow.first { it[id] == rate }
        } != null

    private suspend fun waitForImu(id: String): Boolean =
        withTimeoutOrNull(12_000L) {
            ble.imuDataFlow.first { it.deviceId == id }
        } != null

    private suspend fun runIntegrationTest() {
        log("START: test IBleSensorManager; szukam $DEVICE_NAME")

        // 1. startScanning(), scanStateFlow, availableDevicesFlow, stopScanning().
        ble.startScanning()
        result("startScanning + scanStateFlow", ble.scanStateFlow.value.isScanning)

        val foundDevices = withTimeoutOrNull(15_000L) {
            ble.availableDevicesFlow.first { it.isNotEmpty() }
        }
        val device = foundDevices?.values?.firstOrNull { it.name == DEVICE_NAME }
            ?: foundDevices?.values?.firstOrNull()

        result(
            "availableDevicesFlow",
            device != null,
            if (device != null) "${device.name} (${device.id})" else "Nie znaleziono BLE przez 15 s"
        )

        ble.stopScanning()
        result("stopScanning + scanStateFlow", !ble.scanStateFlow.value.isScanning)
        if (device == null) return

        val id = device.id

        // 2. connect() + connectionStatesFlow.
        ble.connect(id)
        val connected = waitForConnection(id, DeviceConnectionState.DEVICE_STATE_CONNECTED)
        result("connect + connectionStatesFlow", connected, id)
        if (!connected) return

        // 3. imuDataFlow + domyslny readsPerFrame z firmware = 1.
        val receiving = waitForImu(id)
        result("imuDataFlow", receiving, "Pierwsza probka IMU")
        if (!receiving) return

        val defaultRate = waitForRate(id, 1, 2_000L)
        result("receivedReadsPerFrameFlow: startowa wartosc", defaultRate, "oczekiwane 1")

        // Poczekaj na zakonczenie operacji CCCD i requestMtu(247).
        // BleSensorManager zapisuje faktyczne MTU pod tagiem BLE_MTU.
        delay(1_200L)

        // 4. setReadsPerFrame() - kazda wartosc musi byc widoczna w odebranej ramce.
        for (rate in listOf(1, 2, 4, 8, 19, 1)) {
            log("setReadsPerFrame($rate): wysylam polecenie")
            ble.setReadsPerFrame(id, rate.toByte())
            val observed = waitForRate(id, rate)
            result(
                "setReadsPerFrame($rate)",
                observed,
                if (observed) "Potwierdzono w rzeczywistej ramce BLE" else "Brak potwierdzenia w 6 s"
            )
            // Przy 19 probkach zostawiamy wiecej czasu na obserwacje pelnych ramek.
            delay(if (rate == 19) 2_000L else 350L)
        }

        // 5. Bledne wartosci powinny zostac odrzucone przez manager.
        for (invalid in listOf(0, 20)) {
            val before = ble.receivedReadsPerFrameFlow.value[id]
            ble.setReadsPerFrame(id, invalid.toByte())
            delay(750L)
            val after = ble.receivedReadsPerFrameFlow.value[id]
            result(
                "setReadsPerFrame($invalid): walidacja",
                before != null && before == after,
                "przed=$before, po=$after"
            )
        }

        // 6. disconnect() i obserwacja zamkniecia polaczenia.
        ble.disconnect(id)
        result(
            "disconnect + connectionStatesFlow",
            waitForConnection(id, DeviceConnectionState.DEVICE_STATE_DISCONNECTED)
        )

        // 7. Reconnect i disconnectAll() - sprawdzamy obie metody rozlaczania.
        delay(1_000L)
        ble.connect(id)
        val reconnected = waitForConnection(id, DeviceConnectionState.DEVICE_STATE_CONNECTED)
        result("reconnect", reconnected)
        if (reconnected) {
            result("imuDataFlow po reconnect", waitForImu(id))
            ble.disconnectAll()
            result(
                "disconnectAll + connectionStatesFlow",
                waitForConnection(id, DeviceConnectionState.DEVICE_STATE_DISCONNECTED)
            )
        }

        log("ZAKONCZONO: PASS=$passed, FAIL=$failed, lacznie odebrane probki IMU=$sampleCount")
    }

    override fun onDestroy() {
        testJob?.cancel()
        try { ble.stopScanning() } catch (_: Exception) {}
        try { ble.disconnectAll() } catch (_: Exception) {}
        scope.cancel()
        flushPendingFrames()
        super.onDestroy()
    }
}
