package com.example.zpi_android.data.ble

import com.example.zpi_android.data.ImuData

/**
 * Pilnuje, żeby każdy połączony moduł nadawał z docelową częstotliwością (domyślnie 100 Hz).
 *
 * Oba warianty firmware startują z 10 Hz, a aplikacja i analiza zakładają 100 Hz na moduł.
 * Każdy pakiet niesie aktualne `refreshHz`, więc wystarczy obserwować strumień: jeśli moduł nadaje
 * z inną częstotliwością, wysyłamy istniejącą komendę [IBleSensorManager.setRefreshRate].
 *
 * Komendę wysyłamy dopiero po pierwszym pakiecie (wtedy usługi GATT są już wykryte), z odstępem
 * [retryIntervalMs], bo zapis BLE może się nie udać, gdy trwa inna operacja. Po [maxAttempts] próbach
 * przestajemy – diagnostyka pokaże wtedy faktyczną częstotliwość.
 */
class RefreshRateController(
    private val targetHz: Int,
    private val nowMillis: () -> Long,
    private val retryIntervalMs: Long = 2_000,
    private val maxAttempts: Int = 5,
    private val applyRate: (deviceId: String, hz: Byte) -> Unit,
) {
    private class Attempts(var count: Int = 0, var lastAtMs: Long = Long.MIN_VALUE / 2)

    private val attempts = HashMap<String, Attempts>()

    init {
        require(targetHz in 1..255) { "Częstotliwość musi mieścić się w jednym bajcie" }
    }

    /** Sprawdza `refreshHz` próbki i w razie różnicy od docelowej wysyła komendę (z limitem prób i odstępem). */
    @Synchronized
    fun onSample(sample: ImuData) {
        if (sample.refreshHz == targetHz) return
        val state = attempts.getOrPut(sample.deviceId) { Attempts() }
        if (state.count >= maxAttempts) return
        val now = nowMillis()
        if (now - state.lastAtMs < retryIntervalMs) return
        state.count++
        state.lastAtMs = now
        runCatching { applyRate(sample.deviceId, targetHz.toByte()) }
    }

    /** Po rozłączeniu moduł może wrócić z domyślną częstotliwością firmware – zaczynamy od nowa. */
    @Synchronized
    fun forget(deviceId: String) {
        attempts.remove(deviceId)
    }

    /** Liczba wysłanych komend zmiany częstotliwości dla modułu. */
    @Synchronized
    fun attemptsFor(deviceId: String): Int = attempts[deviceId]?.count ?: 0
}
