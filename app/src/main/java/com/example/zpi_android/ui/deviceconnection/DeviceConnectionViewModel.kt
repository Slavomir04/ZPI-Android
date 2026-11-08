package com.example.zpi_android.ui.deviceconnection

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.ble.BleScanState
import com.example.zpi_android.data.ble.BluetoothAvailability
import com.example.zpi_android.data.ble.CompositeSensorManager
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.DeviceInfo
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.data.ble.IBluetoothStateMonitor
import com.example.zpi_android.data.simulation.SimulatedDevice
import com.example.zpi_android.data.simulation.SimulatedGimuHub
import com.example.zpi_android.data.simulation.SimulatedSide
import com.example.zpi_android.data.simulation.SimulationProfile
import com.example.zpi_android.data.simulation.isSimulatedDeviceId
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Stan modułu na liście – z punktu widzenia użytkownika. */
enum class DeviceStatus {
    /** Znaleziony, niepołączony. */
    AVAILABLE,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    /** Był połączony i połączenie zerwało się bez prośby użytkownika. */
    LOST,
    /** Ostatnia próba połączenia się nie udała. */
    FAILED,
}

/** Uprawnienia Bluetooth z perspektywy ekranu. */
enum class PermissionStatus {
    NOT_REQUESTED,
    GRANTED,
    DENIED,
    /** Odmówiono z „nie pytaj ponownie” – zostaje tylko przejście do ustawień systemu. */
    PERMANENTLY_DENIED,
}

/** Moduł GIMU przygotowany do wyświetlenia na liście. */
data class GimuDeviceUi(
    val id: String,
    val name: String,
    /** Krótki, unikalny identyfikator do odróżnienia modułów o tej samej nazwie (np. „…3F:A1”). */
    val shortId: String,
    /** Stan modułu z punktu widzenia użytkownika. */
    val status: DeviceStatus,
    /** Czy moduł pochodzi z symulatora. */
    val isSimulated: Boolean,
    /** Strona ciała symulowanego modułu; `null` dla prawdziwego modułu. */
    val side: SimulatedSide? = null,
    /** Diagnostyka strumienia; `null`, gdy moduł nie jest połączony. */
    val stream: StreamStats? = null,
    /** Opis przyczyny nieudanego połączenia; `null`, gdy nie było nieudanej próby. */
    val failureReason: String? = null,
)

/** Stan panelu symulacji: symulowane moduły i profile ruchu. */
data class SimulationPanelUi(
    /** Symulowane moduły. */
    val devices: List<SimulatedDevice>,
    /** Bieżący profil ruchu. */
    val profile: SimulationProfile,
    /** Gotowe profile do wyboru. */
    val presets: List<SimulationProfile>,
    /** Czy można dodać kolejny symulowany moduł. */
    val canAddDevice: Boolean,
)

/**
 * Jednorazowy komunikat (snackbar); [id] pozwala pokazać dwa razy ten sam tekst.
 *
 * @property id identyfikator komunikatu
 * @property text treść komunikatu
 * @property isError czy komunikat dotyczy błędu
 */
data class UserMessage(val id: Long, val text: String, val isError: Boolean)

data class DeviceConnectionUiState(
    /** Stan Bluetooth w telefonie. */
    val bluetooth: BluetoothAvailability = BluetoothAvailability.OFF,
    /** Stan uprawnień Bluetooth. */
    val permission: PermissionStatus = PermissionStatus.NOT_REQUESTED,
    val isScanning: Boolean = false,
    val hasScanned: Boolean = false,
    /** Połączone, łączące się, rozłączające i te, z którymi zerwało połączenie. */
    val activeDevices: List<GimuDeviceUi> = emptyList(),
    /** Znalezione w skanowaniu (oraz symulowane), niepołączone. */
    val foundDevices: List<GimuDeviceUi> = emptyList(),
    /** Limit jednocześnie połączonych modułów. */
    val maxDevices: Int = CompositeSensorManager.MAX_CONNECTED_DEVICES,
    /** Komunikat do pokazania albo `null`. */
    val message: UserMessage? = null,
    /** Panel symulatora – `null`, gdy symulacja wyłączona flagą. */
    val simulation: SimulationPanelUi? = null,
) {
    /** Czy można skanować i łączyć prawdziwe moduły (uprawnienia przyznane, Bluetooth włączony). */
    val canUseBluetooth: Boolean get() = permission == PermissionStatus.GRANTED && bluetooth == BluetoothAvailability.ON
    /** Liczba połączonych modułów. */
    val connectedCount: Int get() = activeDevices.count { it.status == DeviceStatus.CONNECTED }
    /** Liczba miejsc limitu zajętych przez moduły łączące się, połączone i rozłączające się. */
    val usedSlots: Int get() = activeDevices.count { it.status.occupiesSlot() }
    /** Czy można połączyć kolejny moduł. */
    val canConnectMore: Boolean get() = usedSlots < maxDevices
}

/** Czy moduł w tym stanie zajmuje miejsce w limicie połączeń. */
internal fun DeviceStatus.occupiesSlot(): Boolean =
    this == DeviceStatus.CONNECTING || this == DeviceStatus.CONNECTED || this == DeviceStatus.DISCONNECTING

/** Zdarzenia z ekranu urządzeń. */
sealed interface DeviceConnectionAction {
    /**
     * Wynik sprawdzenia uprawnień przy wejściu / powrocie na ekran.
     *
     * @property granted czy przyznano wszystkie uprawnienia
     */
    data class PermissionsChecked(val granted: Boolean) : DeviceConnectionAction
    /**
     * Odpowiedź z systemowego okna uprawnień.
     *
     * @property granted czy przyznano wszystkie uprawnienia
     * @property permanentlyDenied czy odmówiono z „nie pytaj ponownie”
     */
    data class PermissionsResult(val granted: Boolean, val permanentlyDenied: Boolean) : DeviceConnectionAction
    /** Powrót z systemowego okna „Włączyć Bluetooth?”. */
    data object BluetoothEnableReturned : DeviceConnectionAction
    /** Rozpoczęcie skanowania. */
    data object StartScan : DeviceConnectionAction
    /** Zatrzymanie skanowania. */
    data object StopScan : DeviceConnectionAction
    /**
     * Połączenie z modułem.
     * @property deviceId identyfikator modułu
     */
    data class Connect(val deviceId: String) : DeviceConnectionAction
    /**
     * Rozłączenie modułu.
     * @property deviceId identyfikator modułu
     */
    data class Disconnect(val deviceId: String) : DeviceConnectionAction
    /**
     * Usuwa z listy moduł, z którym zerwało się połączenie.
     *
     * @property deviceId identyfikator modułu
     */
    data class DismissLost(val deviceId: String) : DeviceConnectionAction
    /** Zamknięcie komunikatu. */
    data object DismissMessage : DeviceConnectionAction

    // --- tylko tryb symulacji ---
    /** Dodanie symulowanego modułu. */
    data object AddSimulatedDevice : DeviceConnectionAction
    /**
     * Usunięcie symulowanego modułu.
     * @property deviceId identyfikator modułu
     */
    data class RemoveSimulatedDevice(val deviceId: String) : DeviceConnectionAction
    /**
     * Wybór profilu ruchu symulacji.
     * @property profileName nazwa profilu ([SimulationProfile.name])
     */
    data class SelectSimulationProfile(val profileName: String) : DeviceConnectionAction
    /**
     * Wstrzymanie albo wznowienie nadawania symulowanego modułu.
     * @property deviceId identyfikator modułu
     * @property paused `true` = wstrzymaj nadawanie
     */
    data class SetSimulatedStreamingPaused(val deviceId: String, val paused: Boolean) : DeviceConnectionAction
    /**
     * Symulowana utrata połączenia, jak po wyjściu modułu z zasięgu.
     * @property deviceId identyfikator modułu
     */
    data class SimulateConnectionLoss(val deviceId: String) : DeviceConnectionAction
}

/**
 * Ekran urządzeń GIMU na prawdziwym IBleSensorManager (BLE + ewentualnie symulator).
 *
 * BleSensorManager zgłasza tylko surowe stany (CONNECTING / CONNECTED / DISCONNECTED…). Ten ViewModel
 * dokłada to, czego potrzebuje użytkownik:
 * - nieudane połączenie = CONNECTING → DISCONNECTED albo brak odpowiedzi przez [CONNECT_TIMEOUT_MS];
 * - utrata połączenia = CONNECTED → DISCONNECTED, gdy użytkownik nie prosił o rozłączenie;
 * - limit 2 modułów (BleSensorManager po cichu ignoruje trzeci);
 * - skanowanie ograniczone do [SCAN_DURATION_MS] (oszczędza baterię, Android i tak dławi długie skany);
 * - diagnostyka strumienia z [StreamMeter] (faktyczne Hz, straty, czas od ostatniej próbki).
 */
@HiltViewModel
class DeviceConnectionViewModel @Inject constructor(
    private val sensors: IBleSensorManager,
    private val bluetooth: IBluetoothStateMonitor,
    private val simulator: SimulatedGimuHub,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DeviceConnectionUiState(bluetooth = bluetooth.availability.value))
    val uiState: StateFlow<DeviceConnectionUiState> = _uiState.asStateFlow()

    // Model – zmieniany tylko z wątku głównego (viewModelScope).
    private var available: Map<String, DeviceInfo> = emptyMap()
    private var states: Map<String, DeviceConnectionState> = emptyMap()
    private var statesReceived = false
    private val names = HashMap<String, String>()
    private val requestedDisconnects = HashSet<String>()
    private val lost = LinkedHashSet<String>()
    private val failures = HashMap<String, String>()
    private val connectStartedAt = HashMap<String, Long>()
    private var streamStats: Map<String, StreamStats> = emptyMap()
    private val meter = StreamMeter()
    private var scanJob: Job? = null
    private var messageCounter = 0L

    init {
        viewModelScope.launch { sensors.availableDevicesFlow.collect { onAvailable(it) } }
        viewModelScope.launch { sensors.connectionStatesFlow.collect { onStates(it) } }
        viewModelScope.launch { bluetooth.availability.collect { onBluetooth(it) } }
        // Pomijamy stan zastany (np. błąd z poprzedniego wejścia na ekran) – reagujemy tylko na nowe zdarzenia.
        viewModelScope.launch { sensors.scanStateFlow.drop(1).collect { onScanState(it) } }
        viewModelScope.launch { combine(simulator.devices, simulator.profile) { _, _ -> }.collect { publish() } }
        // ~200 próbek/s – liczymy poza wątkiem głównym; wynik odbieramy raz na sekundę.
        viewModelScope.launch(Dispatchers.Default) { sensors.imuDataFlow.collect { meter.record(it, now()) } }
        viewModelScope.launch {
            while (isActive) {
                delay(TICK_MS)
                onTick()
            }
        }
    }

    /** Obsługuje zdarzenie [action] z ekranu. */
    fun onAction(action: DeviceConnectionAction) {
        when (action) {
            is DeviceConnectionAction.PermissionsChecked -> onPermissionsChecked(action.granted)
            is DeviceConnectionAction.PermissionsResult -> onPermissionsResult(action.granted, action.permanentlyDenied)
            DeviceConnectionAction.BluetoothEnableReturned -> bluetooth.refresh()
            DeviceConnectionAction.StartScan -> startScan()
            DeviceConnectionAction.StopScan -> stopScan()
            is DeviceConnectionAction.Connect -> connect(action.deviceId)
            is DeviceConnectionAction.Disconnect -> disconnect(action.deviceId)
            is DeviceConnectionAction.DismissLost -> { lost.remove(action.deviceId); publish() }
            DeviceConnectionAction.DismissMessage -> _uiState.update { it.copy(message = null) }
            DeviceConnectionAction.AddSimulatedDevice -> {
                if (simulator.addDevice() == null) showMessage("Osiągnięto limit ${SimulatedGimuHub.MAX_SIMULATED_DEVICES} symulowanych urządzeń.", isError = true)
            }
            is DeviceConnectionAction.RemoveSimulatedDevice -> {
                requestedDisconnects += action.deviceId
                simulator.removeDevice(action.deviceId)
            }
            is DeviceConnectionAction.SelectSimulationProfile ->
                SimulationProfile.PRESETS.firstOrNull { it.name == action.profileName }?.let(simulator::setProfile)
            is DeviceConnectionAction.SetSimulatedStreamingPaused -> simulator.setStreamingPaused(action.deviceId, action.paused)
            is DeviceConnectionAction.SimulateConnectionLoss -> simulator.simulateConnectionLoss(action.deviceId)
        }
    }

    // ------------------------------------------------------------------ uprawnienia i Bluetooth

    private fun onPermissionsChecked(granted: Boolean) {
        val current = _uiState.value.permission
        val next = when {
            granted -> PermissionStatus.GRANTED
            current == PermissionStatus.GRANTED -> PermissionStatus.NOT_REQUESTED // cofnięte w ustawieniach
            else -> current
        }
        _uiState.update { it.copy(permission = next) }
        bluetooth.refresh()
    }

    private fun onPermissionsResult(granted: Boolean, permanentlyDenied: Boolean) {
        val next = when {
            granted -> PermissionStatus.GRANTED
            permanentlyDenied -> PermissionStatus.PERMANENTLY_DENIED
            else -> PermissionStatus.DENIED
        }
        _uiState.update { it.copy(permission = next) }
        bluetooth.refresh()
    }

    private fun onBluetooth(availability: BluetoothAvailability) {
        if (availability != BluetoothAvailability.ON && _uiState.value.isScanning) {
            scanJob?.cancel()
            scanJob = null
            _uiState.update { it.copy(isScanning = false) }
        }
        _uiState.update { it.copy(bluetooth = availability) }
    }

    // ------------------------------------------------------------------ skanowanie

    private fun startScan() {
        val state = _uiState.value
        if (!state.canUseBluetooth) {
            showMessage(bluetoothProblem(state), isError = true)
            return
        }
        sensors.startScanning()
        _uiState.update { it.copy(isScanning = true, hasScanned = true) }
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            delay(SCAN_DURATION_MS)
            stopScan()
        }
    }

    /**
     * Skaner BLE zgłosił błąd (`ScanCallback.onScanFailed`): zatrzymujemy „skanowanie” w UI i mówimy dlaczego.
     * Bez tego ekran pokazywałby skanowanie przez [SCAN_DURATION_MS], choć system niczego nie szuka.
     */
    private fun onScanState(scan: BleScanState) {
        val code = scan.errorCode ?: return
        if (code == SCAN_FAILED_ALREADY_STARTED) return // skan i tak trwa – nic do zgłoszenia
        scanJob?.cancel()
        scanJob = null
        _uiState.update { it.copy(isScanning = false) }
        showMessage(scanErrorMessage(code), isError = true)
    }

    private fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (_uiState.value.isScanning) {
            sensors.stopScanning()
            _uiState.update { it.copy(isScanning = false) }
        }
    }

    // ------------------------------------------------------------------ łączenie

    private fun connect(deviceId: String) {
        val state = _uiState.value
        val simulated = isSimulatedDeviceId(deviceId)
        if (!simulated && !state.canUseBluetooth) {
            showMessage(bluetoothProblem(state), isError = true)
            return
        }
        val currentState = states[deviceId]
        if (currentState == DeviceConnectionState.DEVICE_STATE_CONNECTED || currentState == DeviceConnectionState.DEVICE_STATE_CONNECTING) return
        if (!state.canConnectMore) {
            showMessage("Można połączyć maksymalnie ${state.maxDevices} moduły. Rozłącz jeden, aby dodać kolejny.", isError = true)
            return
        }
        if (!simulated) stopScan() // łączenie podczas skanowania bywa na Androidzie zawodne
        failures.remove(deviceId)
        lost.remove(deviceId)
        requestedDisconnects.remove(deviceId)
        connectStartedAt[deviceId] = now()
        sensors.connect(deviceId)
        publish()
    }

    private fun disconnect(deviceId: String) {
        requestedDisconnects += deviceId
        connectStartedAt.remove(deviceId)
        sensors.disconnect(deviceId)
        publish()
    }

    private fun onAvailable(devices: Map<String, DeviceInfo>) {
        available = HashMap(devices)
        devices.values.forEach { info -> info.name?.takeIf { it.isNotBlank() }?.let { names[info.id] = it } }
        publish()
    }

    /** Porównuje nowe stany z poprzednimi i wyciąga z przejść znaczenie dla użytkownika. */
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
        // Urządzenia, które zniknęły z map (np. usunięty moduł symulowany).
        for (id in previous.keys - newStates.keys) {
            lost.remove(id)
            failures.remove(id)
            connectStartedAt.remove(id)
            requestedDisconnects.remove(id)
            meter.forget(id)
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
        // Połączenia zostają (moduły są potrzebne w treningu), ale skanowanie zatrzymujemy.
        if (_uiState.value.isScanning) sensors.stopScanning()
        super.onCleared()
    }

    // ------------------------------------------------------------------ budowanie stanu ekranu

    private fun publish() {
        val simulatedDevices = simulator.devices.value.associateBy { it.id }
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
                isSimulated = isSimulatedDeviceId(id),
                side = simulatedDevices[id]?.side,
                stream = if (status == DeviceStatus.CONNECTED) streamStats[id] else null,
                failureReason = failures[id],
            )
        }
        val order = compareBy<GimuDeviceUi>({ it.isSimulated }, { it.name }, { it.id })
        val active = items.filter { it.status.occupiesSlot() || it.status == DeviceStatus.LOST }.sortedWith(order)
        // Niepołączone pokazujemy tylko, jeśli są w zasięgu (wynik skanowania albo moduł symulowany).
        val found = items.filter { !it.status.occupiesSlot() && it.status != DeviceStatus.LOST && it.id in available }.sortedWith(order)
        val simulation = if (simulator.isEnabled) {
            val devices = simulator.devices.value
            SimulationPanelUi(
                devices = devices,
                profile = simulator.profile.value,
                presets = SimulationProfile.PRESETS,
                canAddDevice = devices.size < SimulatedGimuHub.MAX_SIMULATED_DEVICES,
            )
        } else {
            null
        }
        _uiState.update { it.copy(activeDevices = active, foundDevices = found, simulation = simulation) }
    }

    private fun displayName(id: String): String =
        names[id] ?: simulator.devices.value.firstOrNull { it.id == id }?.name ?: DEFAULT_DEVICE_NAME

    private fun shortId(id: String): String =
        if (isSimulatedDeviceId(id)) id else id.split(':').takeLast(2).joinToString(":", prefix = "…")

    private fun bluetoothProblem(state: DeviceConnectionUiState): String = when {
        state.bluetooth == BluetoothAvailability.UNSUPPORTED -> "To urządzenie nie obsługuje Bluetooth Low Energy."
        state.permission != PermissionStatus.GRANTED -> "Aplikacja potrzebuje uprawnienia do urządzeń w pobliżu."
        else -> "Włącz Bluetooth, aby wyszukać moduły GIMU."
    }

    private fun showMessage(text: String, isError: Boolean) {
        _uiState.update { it.copy(message = UserMessage(++messageCounter, text, isError)) }
    }

    private fun now(): Long = SystemClock.elapsedRealtime()

    /** Czasy skanowania i łączenia. */
    companion object {
        /** Czas skanowania BLE (ms) – potem skanowanie zatrzymuje się samo. */
        const val SCAN_DURATION_MS = 15_000L
        /** Czas oczekiwania na połączenie (ms), po którym próba jest uznana za nieudaną. */
        const val CONNECT_TIMEOUT_MS = 20_000L
        private const val TICK_MS = 1_000L
        private const val DEFAULT_DEVICE_NAME = "Moduł GIMU"
        /** `ScanCallback.SCAN_FAILED_ALREADY_STARTED`. */
        private const val SCAN_FAILED_ALREADY_STARTED = 1
    }
}

/**
 * Komunikat dla użytkownika dla kodu błędu skanowania BLE (`ScanCallback.SCAN_FAILED_*`).
 * Najczęstszy w praktyce jest kod 6: Android pozwala na ok. 5 startów skanowania w 30 s.
 */
internal fun scanErrorMessage(errorCode: Int): String = when (errorCode) {
    2 -> "Nie udało się uruchomić wyszukiwania (błąd rejestracji w systemie). Wyłącz i włącz Bluetooth, potem spróbuj ponownie."
    3 -> "Wewnętrzny błąd Bluetooth podczas wyszukiwania. Spróbuj ponownie za chwilę."
    4 -> "Ten telefon nie obsługuje wyszukiwania modułów BLE w tym trybie."
    5 -> "Bluetooth jest zajęty przez inne aplikacje. Zamknij je albo spróbuj ponownie za chwilę."
    6 -> "Zbyt częste wyszukiwanie – Android chwilowo je zablokował. Poczekaj ok. 30 s i spróbuj ponownie."
    else -> "Nie udało się wyszukać modułów (kod błędu $errorCode)."
}
