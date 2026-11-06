package com.example.zpi_android.data.ble

import android.util.Log
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.simulation.SimulatedGimuHub
import com.example.zpi_android.data.simulation.isSimulatedDeviceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Jedno źródło modułów GIMU dla całej aplikacji: prawdziwe BLE ([BleSensorManager]) + opcjonalnie symulator.
 *
 * Reszta aplikacji (ekran urządzeń, ModuleService, trening) widzi tylko [IBleSensorManager] i nie wie,
 * skąd pochodzą próbki. Polecenia są kierowane po identyfikatorze: `SIM-…` → symulator, reszta → BLE.
 * Listy urządzeń i stany połączeń są sumą obu źródeł, a próbki płyną jednym strumieniem.
 *
 * Dodatkowo, bez zmian w BleSensorManager:
 * - prawdziwy menedżer powstaje dopiero, gdy Bluetooth jest włączony i są uprawnienia
 *   (konstruktor BleSensorManager pobiera skaner raz – przy wyłączonym BT zostałby bez skanera);
 * - wywołania BLE są zabezpieczone przed SecurityException / IllegalStateException (np. BT wyłączony w trakcie);
 * - mapy z BleSensorManager są kopiowane przy odbiorze (on emituje stale tę samą, modyfikowaną mapę);
 * - pilnujemy limitu [maxConnectedDevices] łącznie dla obu źródeł;
 * - [RefreshRateController] ustawia modułom docelowe [targetRefreshHz].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CompositeSensorManager(
    private val createRealManager: () -> IBleSensorManager,
    private val bluetooth: IBluetoothStateMonitor,
    simulator: SimulatedGimuHub,
    scope: CoroutineScope,
    private val maxConnectedDevices: Int = MAX_CONNECTED_DEVICES,
    targetRefreshHz: Int = TARGET_REFRESH_HZ,
    nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Ostrzeżenia diagnostyczne (Logcat). W testach JVM można podać `{}` – android.util.Log nie działa poza Androidem. */
    private val warn: (String, Throwable?) -> Unit = { message, error -> Log.w(TAG, message, error) },
) : IBleSensorManager, IDeviceButtonEvents {

    private val simulator: SimulatedGimuHub? = simulator.takeIf { it.isEnabled }
    private val realManager = MutableStateFlow<IBleSensorManager?>(null)
    private val realLock = Any()

    private val rateController = RefreshRateController(targetHz = targetRefreshHz, nowMillis = nowMillis) { id, hz -> setRefreshRate(id, hz) }

    /** Moduły znalezione w skanowaniu BLE i symulowane – suma obu źródeł (id → informacje o urządzeniu). */
    override val availableDevicesFlow: SharedFlow<HashMap<String, DeviceInfo>> =
        mergeMaps(realManager.flatMapLatest { it?.availableDevicesFlow ?: emptyFlow() }, this.simulator?.availableDevicesFlow)
            .shareIn(scope, SharingStarted.Eagerly, replay = 1)

    /** Stany połączeń modułów z obu źródeł (id → stan). */
    override val connectionStatesFlow: SharedFlow<HashMap<String, DeviceConnectionState>> =
        mergeMaps(realManager.flatMapLatest { it?.connectionStatesFlow ?: emptyFlow() }, this.simulator?.connectionStatesFlow)
            .shareIn(scope, SharingStarted.Eagerly, replay = 1)

    /** Stan skanowania rzeczywistych modułów BLE; symulator nie wymaga skanowania. */
    override val scanStateFlow: StateFlow<BleScanState> =
        realManager.flatMapLatest { it?.scanStateFlow ?: flowOf(BleScanState()) }
            .stateIn(scope, SharingStarted.Eagerly, BleScanState())

    private val _imuDataFlow = MutableSharedFlow<ImuData>(extraBufferCapacity = 1_024, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Próbki IMU z prawdziwych i symulowanych modułów w jednym strumieniu. */
    override val imuDataFlow: SharedFlow<ImuData> = _imuDataFlow.asSharedFlow()

    /** Przycisk: zdarzenia symulatora oraz prawdziwego BLE, jeśli menedżer BLE implementuje [IDeviceButtonEvents]. */
    override val buttonPresses: SharedFlow<DeviceButtonPress> =
        merge(
            realManager.flatMapLatest { (it as? IDeviceButtonEvents)?.buttonPresses ?: emptyFlow() },
            this.simulator?.buttonPresses ?: emptyFlow(),
        ).shareIn(scope, SharingStarted.Eagerly, replay = 0)

    override fun supportsButton(deviceId: String): Boolean =
        if (isSimulatedDeviceId(deviceId)) {
            simulator?.supportsButton(deviceId) == true
        } else {
            (realManager.value as? IDeviceButtonEvents)?.supportsButton(deviceId) == true
        }

    init {
        scope.launch {
            merge(realManager.flatMapLatest { it?.imuDataFlow ?: emptyFlow() }, this@CompositeSensorManager.simulator?.imuDataFlow ?: emptyFlow())
                .collect { sample ->
                    _imuDataFlow.tryEmit(sample)
                    rateController.onSample(sample)
                }
        }
        scope.launch {
            connectionStatesFlow.collect { states ->
                states.forEach { (id, state) -> if (state == DeviceConnectionState.DEVICE_STATE_DISCONNECTED) rateController.forget(id) }
            }
        }
    }

    /** Rozpoczyna skanowanie BLE; tworzy menedżer BLE, jeśli Bluetooth jest włączony i są uprawnienia. */
    override fun startScanning() {
        withRealManager(create = true) { it.startScanning() }
    }

    /** Zatrzymuje skanowanie BLE (symulowane moduły nie wymagają skanowania). */
    override fun stopScanning() {
        withRealManager(create = false) { it.stopScanning() }
    }

    /**
     * Łączy z modułem [deviceId] – symulowanym albo prawdziwym. Pomija połączenie, gdy osiągnięto
     * limit [maxConnectedDevices] liczony łącznie dla obu źródeł.
     */
    override fun connect(deviceId: String) {
        val busy = connectionStatesFlow.replayCache.lastOrNull().orEmpty()
            .count { (id, state) -> id != deviceId && state.occupiesSlot() }
        if (busy >= maxConnectedDevices) {
            warn("Pominięto połączenie z $deviceId: limit $maxConnectedDevices modułów", null)
            return
        }
        if (isSimulatedDeviceId(deviceId)) simulator?.connect(deviceId) else withRealManager(create = true) { it.connect(deviceId) }
    }

    /** Rozłącza moduł [deviceId] w źródle, z którego pochodzi. */
    override fun disconnect(deviceId: String) {
        if (isSimulatedDeviceId(deviceId)) simulator?.disconnect(deviceId) else withRealManager(create = false) { it.disconnect(deviceId) }
    }

    /** Rozłącza wszystkie moduły w obu źródłach. */
    override fun disconnectAll() {
        withRealManager(create = false) { it.disconnectAll() }
        simulator?.disconnectAll()
    }

    /** Ustawia częstotliwość nadawania modułu [deviceId] na [hz] Hz. */
    override fun setRefreshRate(deviceId: String, hz: Byte) {
        if (isSimulatedDeviceId(deviceId)) simulator?.setRefreshRate(deviceId, hz) else withRealManager(create = false) { it.setRefreshRate(deviceId, hz) }
    }

    private fun withRealManager(create: Boolean, action: (IBleSensorManager) -> Unit) {
        val manager = realManager.value ?: if (create) createRealManagerIfPossible() else null
        if (manager == null) {
            warn("Bluetooth niedostępny (wyłączony albo brak uprawnień) – pomijam polecenie", null)
            return
        }
        try {
            action(manager)
        } catch (e: SecurityException) {
            warn("Brak uprawnień Bluetooth", e)
        } catch (e: IllegalStateException) {
            warn("Bluetooth w niewłaściwym stanie", e)
        } catch (e: IllegalArgumentException) {
            warn("Nieprawidłowy adres urządzenia", e)
        }
    }

    private fun createRealManagerIfPossible(): IBleSensorManager? = synchronized(realLock) {
        realManager.value?.let { return it }
        if (bluetooth.availability.value != BluetoothAvailability.ON || !bluetooth.hasPermissions()) return null
        val created = runCatching(createRealManager).onFailure { warn("Nie udało się uruchomić BLE", it) }.getOrNull()
        realManager.value = created
        created
    }

    private fun DeviceConnectionState.occupiesSlot(): Boolean = this != DeviceConnectionState.DEVICE_STATE_DISCONNECTED

    /** Stałe menedżera modułów. */
    companion object {
        /** Domyślny limit jednocześnie połączonych modułów (łącznie BLE i symulowanych). */
        const val MAX_CONNECTED_DEVICES = 2
        /** Docelowa częstotliwość nadawania modułu (Hz). */
        const val TARGET_REFRESH_HZ = 100
        private const val TAG = "CompositeSensorManager"

        /** Suma map z dwóch źródeł; mapa z BLE jest kopiowana, bo BleSensorManager modyfikuje ją z wątku Bluetooth. */
        private fun <V> mergeMaps(real: Flow<HashMap<String, V>>, simulated: Flow<HashMap<String, V>>?): Flow<HashMap<String, V>> =
            combine(
                real.mapNotNull { it.safeCopy() }.onStart { emit(HashMap()) },
                (simulated ?: flowOf(HashMap())).mapNotNull { it.safeCopy() }.onStart { emit(HashMap()) },
            ) { fromBle, fromSimulator -> HashMap(fromBle).apply { putAll(fromSimulator) } }

        private fun <V> HashMap<String, V>.safeCopy(): HashMap<String, V>? {
            repeat(3) {
                try {
                    return HashMap(this)
                } catch (_: ConcurrentModificationException) {
                    // mapa właśnie zmieniana przez wątek BLE – spróbuj jeszcze raz
                }
            }
            return null
        }
    }
}
