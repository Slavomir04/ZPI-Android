package com.example.zpi_android.data.simulation

import android.os.SystemClock
import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.ble.DeviceButtonPress
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.DeviceInfo
import com.example.zpi_android.data.ble.BleScanState
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.data.ble.IDeviceButtonEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Identyfikatory symulowanych modułów zaczynają się od tego prefiksu – po nim rozpoznaje je reszta aplikacji. */
const val SIMULATED_DEVICE_ID_PREFIX = "SIM-"

/** Czy próbka / urządzenie pochodzi z symulatora (metadane, diagnostyka, oznaczanie wyników testowych). */
fun isSimulatedDeviceId(deviceId: String): Boolean = deviceId.startsWith(SIMULATED_DEVICE_ID_PREFIX)

/** Symulowany moduł widoczny w panelu symulacji. */
data class SimulatedDevice(
    /** Identyfikator modułu z prefiksem [SIMULATED_DEVICE_ID_PREFIX]. */
    val id: String,
    /** Nazwa wyświetlana, np. „GIMU-SIM 01 (L)”. */
    val name: String,
    /** Strona ciała, którą „nosi” moduł. */
    val side: SimulatedSide,
    /** Czy moduł „nadaje” (po połączeniu). Wstrzymanie = moduł dalej połączony, ale bez próbek. */
    val isStreamingPaused: Boolean = false,
)

/**
 * Symulowane moduły GIMU z interfejsem [IBleSensorManager] – zachowują się jak prawdziwe czujniki:
 * łączą się z opóźnieniem, po połączeniu same nadają próbki (jak firmware, bez komendy „start”),
 * honorują [setRefreshRate] i mogą niespodziewanie stracić połączenie ([simulateConnectionLoss]
 * albo według planu z profilu – [SimulationProfile.connectionDrop]). Jak prawdziwy moduł, symulowany
 * nie łączy się ponownie sam – wraca tylko, jeśli aplikacja wywoła [connect].
 *
 * Próbki trafiają do [imuDataFlow] w tym samym formacie co z BLE ([ImuData], surowe `Short`, zegar µs 32-bit),
 * więc dalej idą wspólną ścieżką: CompositeSensorManager → ModuleService → moduły → Live Preview.
 *
 * Czas:
 * - wszystkie moduły dzielą jedną oś czasu symulacji (start przy pierwszym połączeniu / zmianie profilu),
 *   więc powtórzenia lewego i prawego modułu wypadają równocześnie;
 * - każdy moduł ma własny, przesunięty zegar kontrolera (jak dwa niezależne mikrokontrolery),
 *   a `receptionTimestampUs` to zegar telefonu z chwili wysłania – jak w BleSensorManager.
 *
 * Gdy [isEnabled] = false (build release), hub jest pusty: nie da się dodać urządzenia.
 */
class SimulatedGimuHub(
    private val scope: CoroutineScope,
    /** Czy symulacja jest włączona; przy `false` nie da się dodać modułu. */
    val isEnabled: Boolean,
    private val nowMicros: () -> Long = { SystemClock.elapsedRealtimeNanos() / 1_000 },
    private val connectDelayMs: Long = 600,
    private val serviceDiscoveryDelayMs: Long = 300,
    private val initialRefreshHz: Int = DEFAULT_REFRESH_HZ,
) : IBleSensorManager, IDeviceButtonEvents, ISimulatedUser {

    private val lock = Any()
    private val states = LinkedHashMap<String, DeviceConnectionState>()
    private val jobs = HashMap<String, Job>()
    private val refreshRates = HashMap<String, Int>()
    /** Do kiedy (zegar telefonu, µs) moduł jest „poza zasięgiem” – próby połączenia się nie udają. */
    private val unreachableUntilUs = HashMap<String, Long>()
    /** Numer serii symulacji, w której moduł ostatnio stracił połączenie wg [ConnectionDrop] (jedno zerwanie na serię). */
    private val droppedInCycle = HashMap<String, Long>()
    private var timelineOriginUs: Long? = null
    /**
     * Od którego miejsca osi czasu (µs od [timelineOriginUs]) moduł zaczyna przebieg ruchu od nowa – patrz [holdStill].
     * Wcześniej nadaje bezruch. Brak wpisu = przebieg od początku osi czasu.
     */
    private val motionOriginUs = HashMap<String, Long>()
    private var nextNumber = 1

    private val _devices = MutableStateFlow<List<SimulatedDevice>>(emptyList())
    /** Symulowane moduły w kolejności dodania. */
    val devices: StateFlow<List<SimulatedDevice>> = _devices.asStateFlow()

    private val _profile = MutableStateFlow(SimulationProfile.SYMMETRIC)
    /** Bieżący profil ruchu, wspólny dla wszystkich modułów. */
    val profile: StateFlow<SimulationProfile> = _profile.asStateFlow()

    private val _availableDevicesFlow = MutableStateFlow(HashMap<String, DeviceInfo>())
    /** Wszystkie symulowane moduły – zawsze „w zasięgu”, bez skanowania. */
    override val availableDevicesFlow: SharedFlow<HashMap<String, DeviceInfo>> = _availableDevicesFlow.asStateFlow()

    private val _connectionStatesFlow = MutableStateFlow(HashMap<String, DeviceConnectionState>())
    /** Stany połączeń symulowanych modułów (id → stan). */
    override val connectionStatesFlow: SharedFlow<HashMap<String, DeviceConnectionState>> = _connectionStatesFlow.asStateFlow()

    /** Symulator nie skanuje BLE: jego urządzenia są dostępne od razu. */
    override val scanStateFlow: StateFlow<BleScanState> = MutableStateFlow(BleScanState()).asStateFlow()

    private val _imuDataFlow = MutableSharedFlow<ImuData>(extraBufferCapacity = 512, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Próbki IMU symulowanych modułów w tym samym formacie co z BLE. */
    override val imuDataFlow: SharedFlow<ImuData> = _imuDataFlow.asSharedFlow()

    private val _buttonPresses = MutableSharedFlow<DeviceButtonPress>(extraBufferCapacity = 16)
    /** Zasymulowane naciśnięcia przycisku (patrz [simulateButtonPress]). */
    override val buttonPresses: SharedFlow<DeviceButtonPress> = _buttonPresses.asSharedFlow()

    /** Symulowane moduły „mają” przycisk – prawdziwy firmware nie wysyła jego stanu (patrz [IDeviceButtonEvents]). */
    override fun supportsButton(deviceId: String): Boolean = isSimulatedDeviceId(deviceId) && deviceId in states

    /**
     * Symuluje krótkie naciśnięcie przycisku funkcyjnego. Jak w prawdziwym module działa tylko,
     * gdy moduł jest połączony (zdarzenie przychodzi przez BLE).
     * @return `false`, gdy moduł nie jest połączony.
     */
    fun simulateButtonPress(deviceId: String): Boolean {
        val connected = synchronized(lock) { states[deviceId] == DeviceConnectionState.DEVICE_STATE_CONNECTED }
        if (!connected) return false
        return _buttonPresses.tryEmit(DeviceButtonPress(deviceId, nowMicros()))
    }

    /** Dodaje moduł (na zmianę lewy / prawy). Zwraca id albo `null`, gdy symulacja wyłączona lub osiągnięto limit. */
    fun addDevice(): String? {
        return synchronized(lock) {
            if (!isEnabled || _devices.value.size >= MAX_SIMULATED_DEVICES) return null
            val existing = _devices.value
            val side = if (existing.count { it.side == SimulatedSide.LEFT } <= existing.count { it.side == SimulatedSide.RIGHT }) SimulatedSide.LEFT else SimulatedSide.RIGHT
            val number = nextNumber++
            val id = SIMULATED_DEVICE_ID_PREFIX + number.toString().padStart(2, '0')
            val device = SimulatedDevice(id = id, name = "GIMU-SIM ${number.toString().padStart(2, '0')} (${side.shortLabel})", side = side)
            _devices.value = existing + device
            states[id] = DeviceConnectionState.DEVICE_STATE_DISCONNECTED
            refreshRates[id] = initialRefreshHz
            publish()
            id
        }
    }

    /** Usuwa moduł z symulacji (rozłącza go i znika z list). */
    fun removeDevice(deviceId: String) {
        synchronized(lock) {
            jobs.remove(deviceId)?.cancel()
            states.remove(deviceId)
            refreshRates.remove(deviceId)
            unreachableUntilUs.remove(deviceId)
            droppedInCycle.remove(deviceId)
            motionOriginUs.remove(deviceId)
            _devices.value = _devices.value.filterNot { it.id == deviceId }
            resetTimelineIfIdle()
            publish()
        }
    }

    /** Zmienia przebieg ruchu wszystkich modułów; nadające moduły zaczynają nową, wspólną oś czasu. */
    fun setProfile(profile: SimulationProfile) {
        synchronized(lock) {
            _profile.value = profile
            timelineOriginUs = null
            motionOriginUs.clear()
            unreachableUntilUs.clear()
            droppedInCycle.clear()
            val streaming = states.filterValues { it == DeviceConnectionState.DEVICE_STATE_CONNECTED }.keys
            streaming.forEach { id ->
                jobs.remove(id)?.cancel()
                jobs[id] = scope.launch(Dispatchers.Default) { stream(id) }
            }
        }
    }

    override fun holdStill(deviceIds: Set<String>, durationMs: Long) {
        synchronized(lock) {
            val origin = timelineOriginUs ?: return
            val holdEndUs = nowMicros() - origin + durationMs * 1_000
            deviceIds.filter { it in states }.forEach { id ->
                motionOriginUs[id] = holdEndUs
                droppedInCycle.remove(id) // nowy przebieg = zaplanowane zerwanie może wystąpić znowu
            }
        }
    }

    /**
     * Czas przebiegu ruchu dla chwili [timelineUs] osi czasu: przed końcem [holdStill] – chwila z bezruchu
     * na początku przebiegu (żeby szum się zmieniał), potem czas od końca bezruchu.
     */
    private fun motionTimeUs(deviceId: String, timelineUs: Long, profile: SimulationProfile): Long {
        val origin = synchronized(lock) { motionOriginUs[deviceId] } ?: return timelineUs
        val sinceOrigin = timelineUs - origin
        if (sinceOrigin >= 0) return sinceOrigin
        return Math.floorMod(timelineUs, maxOf(profile.leadInMs * 1_000L, 1L))
    }

    /** Wstrzymuje / wznawia nadawanie próbek – moduł pozostaje połączony (test „zatrzymania symulatora”). */
    fun setStreamingPaused(deviceId: String, paused: Boolean) {
        synchronized(lock) {
            _devices.value = _devices.value.map { if (it.id == deviceId) it.copy(isStreamingPaused = paused) else it }
        }
    }

    /**
     * Zrywa połączenie tak, jakby moduł wyszedł z zasięgu (aplikacja o to nie prosiła).
     *
     * @param unreachableForMs przez ile ms po zerwaniu próby połączenia mają się nie udawać (0 = od razu osiągalny)
     */
    fun simulateConnectionLoss(deviceId: String, unreachableForMs: Long = 0) {
        synchronized(lock) {
            if (!dropConnectionLocked(deviceId, unreachableForMs)) return
            resetTimelineIfIdle()
            publish()
        }
    }

    /**
     * Wspólna część zerwania: zatrzymuje nadawanie, ustawia stan i okres nieosiągalności.
     * Nie resetuje osi czasu – ćwiczący dalej się rusza, a po ponownym połączeniu przebieg trwa dalej.
     * @return `false`, gdy moduł był już rozłączony.
     */
    private fun dropConnectionLocked(deviceId: String, unreachableForMs: Long): Boolean {
        if (states[deviceId] == null || states[deviceId] == DeviceConnectionState.DEVICE_STATE_DISCONNECTED) return false
        jobs.remove(deviceId)?.cancel()
        states[deviceId] = DeviceConnectionState.DEVICE_STATE_DISCONNECTED
        if (unreachableForMs > 0) unreachableUntilUs[deviceId] = nowMicros() + unreachableForMs * 1_000 else unreachableUntilUs.remove(deviceId)
        return true
    }

    /** Symulowane moduły są zawsze „w zasięgu” – lista nie zależy od skanowania. */
    override fun startScanning() = Unit

    /** Nic nie robi – symulowane moduły nie wymagają skanowania. */
    override fun stopScanning() = Unit

    /** Łączy moduł [deviceId] z opóźnieniem jak w BLE; próbki zaczynają płynąć po „wykryciu usług”. */
    override fun connect(deviceId: String) {
        synchronized(lock) {
            val current = states[deviceId] ?: return
            if (current == DeviceConnectionState.DEVICE_STATE_CONNECTED || current == DeviceConnectionState.DEVICE_STATE_CONNECTING) return
            states[deviceId] = DeviceConnectionState.DEVICE_STATE_CONNECTING
            publish()
            jobs.remove(deviceId)?.cancel()
            jobs[deviceId] = scope.launch(Dispatchers.Default) {
                delay(connectDelayMs)
                synchronized(lock) {
                    if (states[deviceId] != DeviceConnectionState.DEVICE_STATE_CONNECTING) return@launch
                    val unreachableUntil = unreachableUntilUs[deviceId]
                    if (unreachableUntil != null && nowMicros() < unreachableUntil) {
                        // Moduł „poza zasięgiem” – jak nieudane connectGatt: wracamy do rozłączonego.
                        states[deviceId] = DeviceConnectionState.DEVICE_STATE_DISCONNECTED
                        publish()
                        return@launch
                    }
                    unreachableUntilUs.remove(deviceId)
                    states[deviceId] = DeviceConnectionState.DEVICE_STATE_CONNECTED
                    publish()
                }
                delay(serviceDiscoveryDelayMs) // jak w BLE: dane płyną dopiero po wykryciu usług i włączeniu powiadomień
                stream(deviceId)
            }
        }
    }

    /** Rozłącza moduł [deviceId] i zatrzymuje nadawanie jego próbek. */
    override fun disconnect(deviceId: String) {
        synchronized(lock) {
            if (deviceId !in states) return
            jobs.remove(deviceId)?.cancel()
            states[deviceId] = DeviceConnectionState.DEVICE_STATE_DISCONNECTED
            resetTimelineIfIdle()
            publish()
        }
    }

    /** Rozłącza wszystkie symulowane moduły. */
    override fun disconnectAll() {
        synchronized(lock) {
            states.keys.toList().forEach { disconnect(it) }
        }
    }

    /** Zmienia częstotliwość nadawania modułu [deviceId] na [hz] Hz (bajt bez znaku; 0 jest ignorowane). */
    override fun setRefreshRate(deviceId: String, hz: Byte) {
        synchronized(lock) {
            val value = hz.toInt() and 0xFF
            if (value > 0 && deviceId in refreshRates) refreshRates[deviceId] = value
        }
    }

    /** Pętla nadawania jednego modułu: co [TICK_MS] wysyła wszystkie próbki, które „już nastąpiły”. */
    private suspend fun stream(deviceId: String) {
        val device = _devices.value.firstOrNull { it.id == deviceId } ?: return
        val profile = _profile.value
        val deviceSeed = profile.seed xor (deviceId.hashCode().toLong() shl 17)
        val generator = SimulatedMotionGenerator(profile, device.side, deviceSeed)
        val originUs = timelineOrigin()
        // Własny zegar kontrolera: losowy (ale powtarzalny) punkt startu licznika 32-bit, jak po włączeniu zasilania.
        val controllerOffsetUs = Math.floorMod(SimulatedMotionGenerator.mix(deviceSeed, 7L, 0xC10CL), CONTROLLER_CLOCK_RANGE)

        var rate = 0
        var nextIndex = -1L
        while (currentCoroutineContext().isActive) {
            val currentRate = synchronized(lock) { refreshRates[deviceId] } ?: return
            val elapsedUs = nowMicros() - originUs
            val dueIndex = elapsedUs * currentRate / 1_000_000
            if (currentRate != rate || nextIndex < 0) {
                rate = currentRate
                nextIndex = dueIndex
            }
            // Po uśpieniu procesu nie zalewamy aplikacji zaległymi próbkami – to też jest „utrata pakietów”.
            if (dueIndex - nextIndex > MAX_CATCH_UP_SAMPLES) nextIndex = dueIndex - MAX_CATCH_UP_SAMPLES
            val paused = _devices.value.firstOrNull { it.id == deviceId }?.isStreamingPaused == true
            while (nextIndex <= dueIndex) {
                val timelineUs = nextIndex * 1_000_000 / rate
                nextIndex++
                if (paused || generator.isPacketLost(timelineUs)) continue
                // Zegar kontrolera biegnie zawsze naprzód (timelineUs), a przebieg ruchu może zacząć się od nowa.
                val raw = generator.sampleAt(motionTimeUs(deviceId, timelineUs, profile))
                _imuDataFlow.tryEmit(
                    ImuData(
                        deviceId = deviceId,
                        controllerTimestampUs = (controllerOffsetUs + timelineUs) and 0xFFFFFFFFL,
                        receptionTimestampUs = nowMicros(),
                        refreshHz = rate,
                        accelRangeRaw = SIMULATED_ACCEL_RANGE_RAW,
                        gyroRangeRaw = SIMULATED_GYRO_RANGE_RAW,
                        accelX = raw.accelX,
                        accelY = raw.accelY,
                        accelZ = raw.accelZ,
                        gyroX = raw.gyroX,
                        gyroY = raw.gyroY,
                        gyroZ = raw.gyroZ,
                    ),
                )
            }
            if (shouldDropConnection(device, generator, motionTimeUs(deviceId, elapsedUs, profile))) return
            delay(TICK_MS)
        }
    }

    /**
     * Sprawdza zaplanowane zerwanie z profilu ([SimulationProfile.connectionDrop]) i jeśli wypada teraz – zrywa.
     * Jedno zerwanie na serię symulacji; oś czasu biegnie dalej, więc po ponownym połączeniu zerwanie
     * nie powtórzy się w tej samej serii.
     * @return `true`, gdy połączenie zostało zerwane (pętla nadawania ma się zakończyć).
     */
    private fun shouldDropConnection(device: SimulatedDevice, generator: SimulatedMotionGenerator, timelineUs: Long): Boolean {
        val drop = generator.profile.connectionDrop ?: return false
        if (drop.side != null && drop.side != device.side) return false
        val moment = generator.momentAt(timelineUs)
        if (moment.phase != SimulatedMotionGenerator.Phase.REP) return false
        val repsPerSet = generator.profile.repsPerSet
        val repInSet = (moment.repNumber - 1) % repsPerSet + 1
        if (repInSet != drop.duringRep) return false
        val cycle = ((moment.repNumber - 1) / repsPerSet).toLong()
        synchronized(lock) {
            if (droppedInCycle[device.id] == cycle) return false
            droppedInCycle[device.id] = cycle
            if (!dropConnectionLocked(device.id, drop.unreachableForMs)) return false
            publish()
        }
        return true
    }

    private fun timelineOrigin(): Long = synchronized(lock) { timelineOriginUs ?: nowMicros().also { timelineOriginUs = it } }

    /** Gdy żaden moduł nie nadaje, kolejne połączenie zaczyna przebieg od początku (od bezruchu). */
    private fun resetTimelineIfIdle() {
        if (states.values.none { it == DeviceConnectionState.DEVICE_STATE_CONNECTED || it == DeviceConnectionState.DEVICE_STATE_CONNECTING }) {
            timelineOriginUs = null
            motionOriginUs.clear()
        }
    }

    private fun publish() {
        _connectionStatesFlow.value = HashMap(states)
        _availableDevicesFlow.value = HashMap(_devices.value.associate { it.id to DeviceInfo(it.id, it.name) })
    }

    /** Limity i ustawienia domyślne symulatora. */
    companion object {
        /** Największa liczba symulowanych modułów. */
        const val MAX_SIMULATED_DEVICES = 4
        /** Częstotliwość nadawania nowo dodanego modułu (Hz). */
        const val DEFAULT_REFRESH_HZ = 100
        /** Kod zakresu akcelerometru (±4 g), zgodny ze skalą [SimulatedMotionGenerator] i z firmware. */
        private const val SIMULATED_ACCEL_RANGE_RAW = SimulatedMotionGenerator.ACCEL_RANGE_RAW
        /** Kod zakresu żyroskopu (±1000 °/s), zgodny ze skalą [SimulatedMotionGenerator] i z firmware. */
        private const val SIMULATED_GYRO_RANGE_RAW = SimulatedMotionGenerator.GYRO_RANGE_RAW
        private const val TICK_MS = 10L
        private const val MAX_CATCH_UP_SAMPLES = 50L
        private const val CONTROLLER_CLOCK_RANGE = 1L shl 32
    }
}
