package com.example.zpi_android.data.simulation

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.DeviceInfo
import com.example.zpi_android.data.ble.IBleSensorManager
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Symulator modułów pomiarowych o tym samym interfejsie co [com.example.zpi_android.data.ble.BleSensorManager].
 *
 * Przydaje się na emulatorze (brak Bluetooth) albo gdy nie masz czujnika pod ręką. Po [connect] moduł
 * nadaje 100 próbek/s w formacie prawdziwego czujnika (surowe `Short`, zegar µs 32-bit): powtórzenia ~2 s,
 * krótkie przerwy i co jakiś czas pauzę 2–8 s. Dane idą tą samą drogą co z BLE: imuDataFlow → ModuleService → moduły.
 *
 * Domyślnie NIE jest używany. Żeby go włączyć na czas testów, w `di/BleProvider.kt` zamień
 * `return BleSensorManager(context)` na `return SimulatedBleSensorManager(scope)` (i dodaj parametr `scope: CoroutineScope`).
 * Nie commituj tej zmiany.
 */
class SimulatedBleSensorManager(private val scope: CoroutineScope) : IBleSensorManager {

    private val states = HashMap<String, DeviceConnectionState>()
    private val streams = HashMap<String, Job>()

    private val _availableDevicesFlow = MutableSharedFlow<HashMap<String, DeviceInfo>>(replay = 1)
    override val availableDevicesFlow: SharedFlow<HashMap<String, DeviceInfo>> = _availableDevicesFlow.asSharedFlow()

    private val _connectionStatesFlow = MutableSharedFlow<HashMap<String, DeviceConnectionState>>(replay = 1)
    override val connectionStatesFlow: SharedFlow<HashMap<String, DeviceConnectionState>> = _connectionStatesFlow.asSharedFlow()

    private val _imuDataFlow = MutableSharedFlow<ImuData>(extraBufferCapacity = 256)
    override val imuDataFlow: SharedFlow<ImuData> = _imuDataFlow.asSharedFlow()

    init {
        // Symulowany moduł jest od razu „połączony”, żeby trening dało się uruchomić bez ekranu łączenia.
        connect(DEVICE_ID)
    }

    @Synchronized
    override fun startScanning() {
        _availableDevicesFlow.tryEmit(hashMapOf(DEVICE_ID to DeviceInfo(DEVICE_ID, DEVICE_NAME)))
    }

    override fun stopScanning() = Unit

    @Synchronized
    override fun connect(deviceId: String) {
        if (streams[deviceId]?.isActive == true) return
        states[deviceId] = DeviceConnectionState.DEVICE_STATE_CONNECTED
        _connectionStatesFlow.tryEmit(HashMap(states))
        streams[deviceId] = scope.launch(Dispatchers.Default) { generate(deviceId) }
    }

    @Synchronized
    override fun disconnect(deviceId: String) {
        streams.remove(deviceId)?.cancel()
        states[deviceId] = DeviceConnectionState.DEVICE_STATE_DISCONNECTED
        _connectionStatesFlow.tryEmit(HashMap(states))
    }

    @Synchronized
    override fun disconnectAll() {
        states.keys.toList().forEach { disconnect(it) }
    }

    override fun setRefreshRate(deviceId: String, hz: Byte) = Unit

    private suspend fun generate(deviceId: String) {
        val random = Random(System.nanoTime())
        var controllerMicros = random.nextLong(0, 1L shl 32)

        suspend fun emitSample(verticalAcceleration: Float) {
            fun noise() = (random.nextFloat() - 0.5f) * 2f * NOISE_RAW
            _imuDataFlow.emit(
                ImuData(
                    deviceId = deviceId,
                    controllerTimestampUs = controllerMicros,
                    receptionTimestampUs = System.nanoTime() / 1_000,
                    refreshHz = SAMPLE_RATE_HZ,
                    accelX = noise().toShortRaw(),
                    accelY = noise().toShortRaw(),
                    accelZ = ((GRAVITY + verticalAcceleration) / GRAVITY * LSB_PER_G + noise()).toShortRaw(),
                    gyroX = 0,
                    gyroY = 0,
                    gyroZ = 0,
                ),
            )
            controllerMicros = (controllerMicros + SAMPLE_PERIOD_MICROS) and 0xFFFFFFFFL // licznik 32-bit jak w czujniku
            delay(SAMPLE_PERIOD_MILLIS)
        }

        // Pętla kończy się po anulowaniu strumienia (disconnect) – wtedy delay() rzuca CancellationException.
        while (currentCoroutineContext().isActive) {
            val amplitude = random.nextDouble(2.5, 5.0).toFloat()
            for (i in 0 until REP_SAMPLES) emitSample(amplitude * sin(2.0 * PI * i / REP_SAMPLES).toFloat())
            val restSamples = if (random.nextInt(3) == 0) random.nextInt(200, 800) else SHORT_REST_SAMPLES
            repeat(restSamples) { emitSample(0f) }
        }
    }

    private fun Float.toShortRaw(): Short = roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    companion object {
        const val DEVICE_ID = "SI:MU:LA:TO:R0:01"
        const val DEVICE_NAME = "Symulator IMU"
        private const val GRAVITY = 9.80665f
        private const val LSB_PER_G = 4096f              // jak BMI270 w zakresie ±8 g (moduły i tak kalibrują się same)
        private const val NOISE_RAW = 20f
        private const val SAMPLE_RATE_HZ = 100
        private const val SAMPLE_PERIOD_MILLIS = 10L
        private const val SAMPLE_PERIOD_MICROS = SAMPLE_PERIOD_MILLIS * 1_000
        private const val REP_SAMPLES = 200               // 2 s
        private const val SHORT_REST_SAMPLES = 40         // 0,4 s
    }
}
