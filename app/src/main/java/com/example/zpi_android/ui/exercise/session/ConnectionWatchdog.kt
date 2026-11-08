package com.example.zpi_android.ui.exercise.session

import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.domain.exercise.ConnectionGapRecord

/**
 * Pilnuje połączenia z modułami używanymi w trwającej serii i próbuje je odzyskać.
 *
 * Moduł BLE sam nie łączy się ponownie – musi to zrobić telefon. Gdy obserwowany moduł zmieni stan
 * z połączonego na rozłączony, zaczyna się **przerwa** ([Outage]):
 * - od razu i potem co [retryIntervalMs] (gdy poprzednia próba się skończyła) wywołujemy [connect],
 * - przez [graceMs] przerwa jest „w oknie” – UI odlicza, seria trwa dalej (zegar serii nie staje),
 * - po upływie okna przerwa ma `gaveUp = true` – UI pyta, co dalej ([extendGrace] = „Czekaj dalej”).
 *   Próby łączenia trwają dalej do końca serii: jeśli moduł wróci później, pomiar też wraca.
 * Gdy moduł znów jest połączony, przerwa się zamyka i trafia do [finishedGaps] (do zapisu w wyniku serii).
 *
 * Klasa jest czystą logiką z wstrzykniętym zegarem – wywołuj ją z jednego wątku (ViewModel, wątek główny).
 *
 * @param graceMs okno oczekiwania na powrót modułu (ustalone: 10 s)
 * @param retryIntervalMs minimalny odstęp między kolejnymi próbami połączenia
 * @param nowMs zegar monotoniczny w ms (w aplikacji `SystemClock.elapsedRealtime`)
 * @param connect próba połączenia z modułem (wyjątki są łapane – np. wyłączony Bluetooth)
 */
class ConnectionWatchdog(
    private val graceMs: Long = DEFAULT_GRACE_MS,
    private val retryIntervalMs: Long = DEFAULT_RETRY_INTERVAL_MS,
    private val nowMs: () -> Long,
    private val connect: (deviceId: String) -> Unit,
) {
    init {
        require(graceMs > 0 && retryIntervalMs > 0)
    }

    /**
     * Trwająca przerwa w połączeniu jednego modułu.
     *
     * @property deviceId moduł
     * @property lostAtMs chwila utraty połączenia (zegar [nowMs])
     * @property deadlineMs koniec okna oczekiwania; po nim [gaveUp]
     * @property attempts liczba prób połączenia
     */
    data class Outage(
        val deviceId: String,
        val lostAtMs: Long,
        val deadlineMs: Long,
        val attempts: Int,
        internal val lastAttemptAtMs: Long,
    ) {
        /** Ile ms zostało do końca okna oczekiwania (0 po jego upływie). */
        fun remainingMs(nowMs: Long): Long = (deadlineMs - nowMs).coerceAtLeast(0)
        /** Czy okno oczekiwania minęło. */
        fun gaveUp(nowMs: Long): Boolean = nowMs >= deadlineMs
    }

    private var watched: Set<String> = emptySet()
    private var setStartedAtMs = 0L
    private var states: Map<String, DeviceConnectionState> = emptyMap()
    private val outages = LinkedHashMap<String, Outage>()
    private val gaps = ArrayList<ConnectionGapRecord>()

    /** Trwające przerwy (kolejność utraty połączenia). */
    val activeOutages: List<Outage> get() = outages.values.toList()

    /** Zakończone przerwy bieżącej serii – moduł wrócił. */
    val finishedGaps: List<ConnectionGapRecord> get() = gaps.toList()

    /** Obserwowane moduły. */
    val watchedDevices: Set<String> get() = watched

    /** Czy któryś z obserwowanych modułów jest teraz połączony (pomiar trwa przynajmniej z jednego). */
    val anyWatchedConnected: Boolean
        get() = watched.any { states[it] == DeviceConnectionState.DEVICE_STATE_CONNECTED }

    /**
     * Zaczyna pilnować modułów [deviceIds] (start serii). Kasuje przerwy z poprzedniej serii.
     *
     * @param initialStates bieżący stan połączeń – moduł już rozłączony w chwili startu nie otwiera przerwy
     */
    fun watch(deviceIds: Set<String>, initialStates: Map<String, DeviceConnectionState>) {
        watched = deviceIds
        setStartedAtMs = nowMs()
        states = initialStates
        outages.clear()
        gaps.clear()
    }

    /**
     * Kończy pilnowanie (koniec serii) i zwraca wszystkie przerwy serii – także te, które trwały do jej końca
     * (`restored = false`).
     */
    fun finish(): List<ConnectionGapRecord> {
        val now = nowMs()
        val unfinished = outages.values.map { gapRecord(it, now, restored = false) }
        val all = (gaps + unfinished).sortedBy { it.startOffsetMs }
        watched = emptySet()
        outages.clear()
        gaps.clear()
        return all
    }

    /**
     * Nowy stan połączeń z BLE. Otwiera przerwę przy utracie połączenia, zamyka przy powrocie
     * i ponawia próbę, gdy poprzednia się nie udała.
     *
     * @return `true`, gdy zmienił się zbiór trwających przerw (UI do odświeżenia)
     */
    fun onStates(newStates: Map<String, DeviceConnectionState>): Boolean {
        val previous = states
        states = newStates
        if (watched.isEmpty()) return false
        val now = nowMs()
        var changed = false
        for (id in watched) {
            val before = previous[id]
            val after = newStates[id]
            val outage = outages[id]
            when {
                outage == null && before == DeviceConnectionState.DEVICE_STATE_CONNECTED && after.isDisconnected() -> {
                    outages[id] = Outage(id, lostAtMs = now, deadlineMs = now + graceMs, attempts = 0, lastAttemptAtMs = Long.MIN_VALUE / 2)
                    attemptReconnect(id, now)
                    changed = true
                }
                outage != null && after == DeviceConnectionState.DEVICE_STATE_CONNECTED -> {
                    outages.remove(id)
                    gaps += gapRecord(outage, now, restored = true)
                    changed = true
                }
                outage != null && after.isDisconnected() && before != after -> {
                    // Poprzednia próba się nie udała (CONNECTING → DISCONNECTED) – ponawiamy z zachowaniem odstępu.
                    attemptReconnect(id, now)
                }
            }
        }
        return changed
    }

    /**
     * Wywoływane cyklicznie (np. co sekundę): ponawia próby, którym minął odstęp, i zgłasza upływ okna.
     *
     * @return `true`, gdy UI powinno się odświeżyć (zmiana odliczania albo upływ okna)
     */
    fun tick(): Boolean {
        if (outages.isEmpty()) return false
        val now = nowMs()
        for (id in outages.keys.toList()) {
            if (states[id].isDisconnected()) attemptReconnect(id, now)
        }
        return true
    }

    /** „Czekaj dalej”: każda przerwa po upływie okna dostaje nowe okno [graceMs] od teraz. */
    fun extendGrace() {
        val now = nowMs()
        for ((id, outage) in outages.entries.toList()) {
            if (outage.gaveUp(now)) outages[id] = outage.copy(deadlineMs = now + graceMs)
        }
    }

    private fun attemptReconnect(deviceId: String, now: Long) {
        val outage = outages[deviceId] ?: return
        if (now - outage.lastAttemptAtMs < retryIntervalMs) return
        outages[deviceId] = outage.copy(attempts = outage.attempts + 1, lastAttemptAtMs = now)
        runCatching { connect(deviceId) }
    }

    private fun gapRecord(outage: Outage, now: Long, restored: Boolean) = ConnectionGapRecord(
        deviceId = outage.deviceId,
        startOffsetMs = (outage.lostAtMs - setStartedAtMs).coerceAtLeast(0),
        durationMs = (now - outage.lostAtMs).coerceAtLeast(0),
        restored = restored,
    )

    private fun DeviceConnectionState?.isDisconnected(): Boolean =
        this == null || this == DeviceConnectionState.DEVICE_STATE_DISCONNECTED

    /** Wartości domyślne. */
    companion object {
        /** Okno oczekiwania na powrót modułu w trakcie serii. */
        const val DEFAULT_GRACE_MS = 10_000L
        /** Minimalny odstęp między próbami połączenia. */
        const val DEFAULT_RETRY_INTERVAL_MS = 2_000L
    }
}
