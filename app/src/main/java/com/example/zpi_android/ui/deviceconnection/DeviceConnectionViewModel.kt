package com.example.zpi_android.ui.deviceconnection

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.ble.BleScanState
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.DeviceInfo
import com.example.zpi_android.data.ble.IBleSensorManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class BluetoothAvailability {
    UNSUPPORTED,
    OFF,
    ON,
}

enum class PermissionStatus {
    NOT_REQUESTED,
    GRANTED,
    DENIED,
    // Odmowa z „nie pytaj ponownie” – zostaje tylko przejście do ustawień systemu.
    PERMANENTLY_DENIED,
}

enum class DeviceStatus {
    AVAILABLE,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    // Połączenie zerwało się bez prośby użytkownika.
    LOST,
    FAILED,
}

data class GimuDeviceUi(
    val id: String,
    val name: String,
    val shortId: String,
    val status: DeviceStatus,
    val stream: StreamStats? = null,
    /** Time between connection events with the module in ms, as Android last reported it. */
    val connectionIntervalMs: Double? = null,
    val failureReason: String? = null,
)

data class UserMessage(val id: Long, val text: String, val isError: Boolean)

data class DeviceConnectionUiState(
    val bluetooth: BluetoothAvailability = BluetoothAvailability.OFF,
    val permission: PermissionStatus = PermissionStatus.NOT_REQUESTED,
    val isScanning: Boolean = false,
    val hasScanned: Boolean = false,
    val activeDevices: List<GimuDeviceUi> = emptyList(),
    val foundDevices: List<GimuDeviceUi> = emptyList(),
    val maxDevices: Int = MAX_CONNECTED_DEVICES,
    val message: UserMessage? = null,
) {
    val canUseBluetooth: Boolean get() = permission == PermissionStatus.GRANTED && bluetooth == BluetoothAvailability.ON
    val connectedCount: Int get() = activeDevices.count { it.status == DeviceStatus.CONNECTED }
    val usedSlots: Int get() = activeDevices.count { it.status.occupiesSlot() }
    val canConnectMore: Boolean get() = usedSlots < maxDevices

    companion object {
        // Tyle samo przyjmuje BleSensorManager (maxDeviceCount).
        const val MAX_CONNECTED_DEVICES = 2
    }
}

internal fun DeviceStatus.occupiesSlot(): Boolean =
    this == DeviceStatus.CONNECTING || this == DeviceStatus.CONNECTED || this == DeviceStatus.DISCONNECTING

sealed interface DeviceConnectionAction {
    data class PermissionsChecked(val granted: Boolean) : DeviceConnectionAction
    data class PermissionsResult(val granted: Boolean, val permanentlyDenied: Boolean) : DeviceConnectionAction
    data class BluetoothChecked(val availability: BluetoothAvailability) : DeviceConnectionAction
    data object StartScan : DeviceConnectionAction
    data object StopScan : DeviceConnectionAction
    data class Connect(val deviceId: String) : DeviceConnectionAction
    data class Disconnect(val deviceId: String) : DeviceConnectionAction
    data class DismissLost(val deviceId: String) : DeviceConnectionAction
    data object DismissMessage : DeviceConnectionAction
}

@HiltViewModel
class DeviceConnectionViewModel @Inject constructor(
    private val sensors: IBleSensorManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DeviceConnectionUiState())
    val uiState: StateFlow<DeviceConnectionUiState> = _uiState.asStateFlow()

    // Zmieniane tylko z wątku głównego (viewModelScope).
    private var available: Map<String, DeviceInfo> = emptyMap()
    private var states: Map<String, DeviceConnectionState> = emptyMap()
    private var statesReceived = false
    private val names = HashMap<String, String>()
    private val requestedDisconnects = HashSet<String>()
    private val lost = LinkedHashSet<String>()
    private val failures = HashMap<String, String>()
    private val connectStartedAt = HashMap<String, Long>()
    private var streamStats: Map<String, StreamStats> = emptyMap()
    private var connectionIntervals: Map<String, Double> = emptyMap()
    private val meter = StreamMeter()
    private var scanJob: Job? = null
    private var messageCounter = 0L

    init {
        viewModelScope.launch { sensors.availableDevicesFlow.collect { onAvailable(it) } }
        viewModelScope.launch { sensors.connectionStatesFlow.collect { onStates(it) } }
        viewModelScope.launch {
            sensors.connectionIntervalsMsFlow.collect {
                connectionIntervals = it
                publish()
            }
        }
        // Pomijamy stan zastany (np. błąd z poprzedniego wejścia na ekran).
        viewModelScope.launch { sensors.scanStateFlow.drop(1).collect { onScanState(it) } }
        // Kilkaset próbek/s – liczymy poza wątkiem głównym, wynik odbieramy raz na sekundę.
        viewModelScope.launch(Dispatchers.Default) { sensors.imuDataFlow.collect { meter.record(it, now()) } }
        viewModelScope.launch {
            while (isActive) {
                delay(TICK_MS)
                onTick()
            }
        }
    }

    fun onAction(action: DeviceConnectionAction) {
        when (action) {
            is DeviceConnectionAction.PermissionsChecked -> onPermissionsChecked(action.granted)
            is DeviceConnectionAction.PermissionsResult -> onPermissionsResult(action.granted, action.permanentlyDenied)
            is DeviceConnectionAction.BluetoothChecked -> onBluetooth(action.availability)
            DeviceConnectionAction.StartScan -> startScan()
            DeviceConnectionAction.StopScan -> stopScan()
            is DeviceConnectionAction.Connect -> connect(action.deviceId)
            is DeviceConnectionAction.Disconnect -> disconnect(action.deviceId)
            is DeviceConnectionAction.DismissLost -> {
                lost.remove(action.deviceId)
                publish()
            }
            DeviceConnectionAction.DismissMessage -> _uiState.update { it.copy(message = null) }
        }
    }

    private fun onPermissionsChecked(granted: Boolean) {
        val current = _uiState.value.permission
        val next = when {
            granted -> PermissionStatus.GRANTED
            current == PermissionStatus.GRANTED -> PermissionStatus.NOT_REQUESTED // cofnięte w ustawieniach
            else -> current
        }
        _uiState.update { it.copy(permission = next) }
    }

    private fun onPermissionsResult(granted: Boolean, permanentlyDenied: Boolean) {
        val next = when {
            granted -> PermissionStatus.GRANTED
            permanentlyDenied -> PermissionStatus.PERMANENTLY_DENIED
            else -> PermissionStatus.DENIED
        }
        _uiState.update { it.copy(permission = next) }
    }

    private fun onBluetooth(availability: BluetoothAvailability) {
        if (availability != BluetoothAvailability.ON && _uiState.value.isScanning) {
            scanJob?.cancel()
            scanJob = null
            _uiState.update { it.copy(isScanning = false) }
        }
        _uiState.update { it.copy(bluetooth = availability) }
    }

    private fun startScan() {
        val state = _uiState.value
        if (!state.canUseBluetooth) {
            showMessage(bluetoothProblem(state), isError = true)
            return
        }
        try {
            sensors.startScanning()
        } catch (error: RuntimeException) {
            onBluetoothFailure(error)
            return
        }
        _uiState.update { it.copy(isScanning = true, hasScanned = true) }
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            delay(SCAN_DURATION_MS)
            stopScan()
        }
    }

    private fun onScanState(scan: BleScanState) {
        val code = scan.errorCode ?: return
        if (code == SCAN_FAILED_ALREADY_STARTED) return
        scanJob?.cancel()
        scanJob = null
        _uiState.update { it.copy(isScanning = false) }
        showMessage(scanErrorMessage(code), isError = true)
    }

    private fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (_uiState.value.isScanning) {
            runCatching { sensors.stopScanning() }
            _uiState.update { it.copy(isScanning = false) }
        }
    }

    private fun connect(deviceId: String) {
        val state = _uiState.value
        if (!state.canUseBluetooth) {
            showMessage(bluetoothProblem(state), isError = true)
            return
        }
        val currentState = states[deviceId]
        if (currentState == DeviceConnectionState.DEVICE_STATE_CONNECTED || currentState == DeviceConnectionState.DEVICE_STATE_CONNECTING) return
        if (!state.canConnectMore) {
            showMessage("Można połączyć maksymalnie ${state.maxDevices} moduły. Rozłącz jeden, aby dodać kolejny.", isError = true)
            return
        }
        stopScan() // łączenie podczas skanowania bywa na Androidzie zawodne
        failures.remove(deviceId)
        lost.remove(deviceId)
        requestedDisconnects.remove(deviceId)
        try {
            sensors.connect(deviceId)
        } catch (error: RuntimeException) {
            failures[deviceId] = "Nie udało się połączyć"
            onBluetoothFailure(error)
            publish()
            return
        }
        connectStartedAt[deviceId] = now()
        publish()
    }

    private fun disconnect(deviceId: String) {
        requestedDisconnects += deviceId
        connectStartedAt.remove(deviceId)
        sensors.disconnect(deviceId)
        publish()
    }

    // BleSensorManager zgłasza wyłączony Bluetooth i brak uprawnień wyjątkiem.
    private fun onBluetoothFailure(error: RuntimeException) {
        if (error is SecurityException) {
            _uiState.update { it.copy(permission = PermissionStatus.NOT_REQUESTED) }
            showMessage("Aplikacja potrzebuje uprawnienia do urządzeń w pobliżu.", isError = true)
        } else {
            _uiState.update { it.copy(bluetooth = BluetoothAvailability.OFF, isScanning = false) }
            showMessage("Włącz Bluetooth, aby wyszukać moduły GIMU.", isError = true)
        }
    }

    private fun onAvailable(devices: Map<String, DeviceInfo>) {
        available = HashMap(devices)
        devices.values.forEach { info -> info.name?.takeIf { it.isNotBlank() }?.let { names[info.id] = it } }
        publish()
    }

    private fun onStates(newStates: Map<String, DeviceConnectionState>) {
        val previous = states
        val announce = statesReceived // pierwsza emisja to stan zastany – bez komunikatów
        states = HashMap(newStates)
        statesReceived = true

        for ((id, state) in newStates) {
            val before = previous[id]
            when (state) {
                DeviceConnectionState.DEVICE_STATE_CONNECTED -> if (before != DeviceConnectionState.DEVICE_STATE_CONNECTED) {
                    val initiatedHere = connectStartedAt.remove(id) != null
                    failures.remove(id)
                    lost.remove(id)
                    if (announce && initiatedHere) showMessage("Połączono: ${displayName(id)}", isError = false)
                }
                DeviceConnectionState.DEVICE_STATE_DISCONNECTED -> if (before != null && before != DeviceConnectionState.DEVICE_STATE_DISCONNECTED) {
                    val wasConnecting = connectStartedAt.remove(id) != null
                    meter.forget(id)
                    when {
                        requestedDisconnects.remove(id) -> Unit
                        wasConnecting || before == DeviceConnectionState.DEVICE_STATE_CONNECTING -> {
                            failures[id] = "Nie udało się połączyć"
                            if (announce) showMessage("Nie udało się połączyć z ${displayName(id)}. Sprawdź, czy moduł jest włączony i w zasięgu.", isError = true)
                        }
                        before == DeviceConnectionState.DEVICE_STATE_CONNECTED -> {
                            lost += id
                            if (announce) showMessage("Utracono połączenie z ${displayName(id)}.", isError = true)
                        }
                    }
                }
                else -> Unit
            }
        }
        publish()
    }

    private fun onTick() {
        val now = now()
        streamStats = meter.snapshot(now)
        val timedOut = connectStartedAt.filter { (id, startedAt) ->
            now - startedAt > CONNECT_TIMEOUT_MS && states[id] != DeviceConnectionState.DEVICE_STATE_CONNECTED
        }.keys
        for (id in timedOut) {
            connectStartedAt.remove(id)
            failures[id] = "Brak odpowiedzi modułu"
            requestedDisconnects += id
            sensors.disconnect(id)
            showMessage("${displayName(id)} nie odpowiada. Spróbuj ponownie bliżej modułu.", isError = true)
        }
        publish()
    }

    override fun onCleared() {
        // Połączenia zostają (moduły są potrzebne w treningu), skanowanie zatrzymujemy.
        if (_uiState.value.isScanning) runCatching { sensors.stopScanning() }
        super.onCleared()
    }

    private fun publish() {
        val ids = LinkedHashSet<String>().apply {
            addAll(available.keys)
            addAll(states.keys)
            addAll(connectStartedAt.keys)
            addAll(lost)
        }
        val items = ids.map { id ->
            val state = states[id]
            val status = when {
                state == DeviceConnectionState.DEVICE_STATE_CONNECTED -> DeviceStatus.CONNECTED
                state == DeviceConnectionState.DEVICE_STATE_CONNECTING || id in connectStartedAt -> DeviceStatus.CONNECTING
                state == DeviceConnectionState.DEVICE_STATE_DISCONNECTING -> DeviceStatus.DISCONNECTING
                id in lost -> DeviceStatus.LOST
                id in failures -> DeviceStatus.FAILED
                else -> DeviceStatus.AVAILABLE
            }
            GimuDeviceUi(
                id = id,
                name = displayName(id),
                shortId = shortId(id),
                status = status,
                stream = if (status == DeviceStatus.CONNECTED) streamStats[id] else null,
                connectionIntervalMs = if (status == DeviceStatus.CONNECTED) connectionIntervals[id] else null,
                failureReason = failures[id],
            )
        }
        val order = compareBy<GimuDeviceUi>({ it.name }, { it.id })
        val active = items.filter { it.status.occupiesSlot() || it.status == DeviceStatus.LOST }.sortedWith(order)
        // Niepołączone pokazujemy tylko, jeśli są w wynikach skanowania.
        val found = items.filter { !it.status.occupiesSlot() && it.status != DeviceStatus.LOST && it.id in available }.sortedWith(order)
        _uiState.update { it.copy(activeDevices = active, foundDevices = found) }
    }

    private fun displayName(id: String): String = names[id] ?: DEFAULT_DEVICE_NAME

    private fun shortId(id: String): String = id.split(':').takeLast(2).joinToString(":", prefix = "…")

    private fun bluetoothProblem(state: DeviceConnectionUiState): String = when {
        state.bluetooth == BluetoothAvailability.UNSUPPORTED -> "To urządzenie nie obsługuje Bluetooth Low Energy."
        state.permission != PermissionStatus.GRANTED -> "Aplikacja potrzebuje uprawnienia do urządzeń w pobliżu."
        else -> "Włącz Bluetooth, aby wyszukać moduły GIMU."
    }

    private fun showMessage(text: String, isError: Boolean) {
        _uiState.update { it.copy(message = UserMessage(++messageCounter, text, isError)) }
    }

    private fun now(): Long = SystemClock.elapsedRealtime()

    companion object {
        const val SCAN_DURATION_MS = 15_000L
        const val CONNECT_TIMEOUT_MS = 20_000L
        private const val TICK_MS = 1_000L
        private const val DEFAULT_DEVICE_NAME = "Moduł GIMU"
        private const val SCAN_FAILED_ALREADY_STARTED = 1
    }
}

internal fun scanErrorMessage(errorCode: Int): String = when (errorCode) {
    2 -> "Nie udało się uruchomić wyszukiwania (błąd rejestracji w systemie). Wyłącz i włącz Bluetooth, potem spróbuj ponownie."
    3 -> "Wewnętrzny błąd Bluetooth podczas wyszukiwania. Spróbuj ponownie za chwilę."
    4 -> "Ten telefon nie obsługuje wyszukiwania modułów BLE w tym trybie."
    5 -> "Bluetooth jest zajęty przez inne aplikacje. Zamknij je albo spróbuj ponownie za chwilę."
    6 -> "Zbyt częste wyszukiwanie – Android chwilowo je zablokował. Poczekaj ok. 30 s i spróbuj ponownie."
    else -> "Nie udało się wyszukać modułów (kod błędu $errorCode)."
}
