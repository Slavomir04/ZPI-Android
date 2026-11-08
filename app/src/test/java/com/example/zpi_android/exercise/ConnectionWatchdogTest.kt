package com.example.zpi_android.exercise

import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.DeviceConnectionState.DEVICE_STATE_CONNECTED
import com.example.zpi_android.data.ble.DeviceConnectionState.DEVICE_STATE_CONNECTING
import com.example.zpi_android.data.ble.DeviceConnectionState.DEVICE_STATE_DISCONNECTED
import com.example.zpi_android.ui.exercise.session.ConnectionWatchdog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ponowne łączenie w trakcie serii: okno 10 s, ponawianie prób, zapis przerw. */
class ConnectionWatchdogTest {

    private var now = 0L
    private val attempts = mutableListOf<Pair<Long, String>>()
    private val watchdog = ConnectionWatchdog(
        graceMs = 10_000,
        retryIntervalMs = 2_000,
        nowMs = { now },
        connect = { attempts += now to it },
    )

    private fun states(vararg pairs: Pair<String, DeviceConnectionState>) = mapOf(*pairs)

    @Test
    fun `utrata polaczenia otwiera przerwe i od razu probuje polaczyc`() {
        watchdog.watch(setOf("A"), states("A" to DEVICE_STATE_CONNECTED))
        now = 5_000
        assertTrue(watchdog.onStates(states("A" to DEVICE_STATE_DISCONNECTED)))

        val outage = watchdog.activeOutages.single()
        assertEquals("A", outage.deviceId)
        assertEquals(10_000, outage.remainingMs(now))
        assertEquals(listOf(5_000L to "A"), attempts)
        assertFalse(watchdog.anyWatchedConnected)
    }

    @Test
    fun `ponawia proby z odstepem i po powrocie zapisuje przerwe`() {
        watchdog.watch(setOf("A"), states("A" to DEVICE_STATE_CONNECTED))
        now = 1_000
        watchdog.onStates(states("A" to DEVICE_STATE_DISCONNECTED))     // próba 1 (t = 1 s)
        watchdog.onStates(states("A" to DEVICE_STATE_CONNECTING))
        now = 1_500
        watchdog.onStates(states("A" to DEVICE_STATE_DISCONNECTED))     // nieudana – za wcześnie na kolejną
        assertEquals(1, attempts.size)
        now = 3_000
        watchdog.tick()                                                 // próba 2 (t = 3 s)
        assertEquals(2, attempts.size)

        now = 4_200
        assertTrue(watchdog.onStates(states("A" to DEVICE_STATE_CONNECTED)))
        assertTrue(watchdog.activeOutages.isEmpty())

        now = 20_000
        val gaps = watchdog.finish()
        assertEquals(1, gaps.size)
        assertEquals(1_000, gaps[0].startOffsetMs)
        assertEquals(3_200, gaps[0].durationMs)
        assertTrue(gaps[0].restored)
    }

    @Test
    fun `po 10 s okno mija, czekaj dalej daje nowe okno, proby trwaja`() {
        watchdog.watch(setOf("A"), states("A" to DEVICE_STATE_CONNECTED))
        now = 0
        watchdog.onStates(states("A" to DEVICE_STATE_DISCONNECTED))
        now = 9_999
        assertFalse(watchdog.activeOutages.single().gaveUp(now))
        now = 10_000
        assertTrue(watchdog.activeOutages.single().gaveUp(now))

        watchdog.extendGrace()
        assertEquals(10_000, watchdog.activeOutages.single().remainingMs(now))

        val before = attempts.size
        now = 12_500
        watchdog.tick()
        assertEquals("po upływie okna dalej próbujemy w tle", before + 1, attempts.size)
    }

    @Test
    fun `dwa moduly - pomiar trwa z pozostalego, przerwa niezamknieta na koncu serii`() {
        watchdog.watch(setOf("L", "R"), states("L" to DEVICE_STATE_CONNECTED, "R" to DEVICE_STATE_CONNECTED))
        now = 2_000
        watchdog.onStates(states("L" to DEVICE_STATE_CONNECTED, "R" to DEVICE_STATE_DISCONNECTED))
        assertTrue(watchdog.anyWatchedConnected)
        assertEquals(listOf("R"), watchdog.activeOutages.map { it.deviceId })

        now = 7_000
        val gaps = watchdog.finish()
        assertEquals(1, gaps.size)
        assertEquals("R", gaps[0].deviceId)
        assertEquals(5_000, gaps[0].durationMs)
        assertFalse(gaps[0].restored)
    }

    @Test
    fun `modul nieobserwowany albo juz rozlaczony przy starcie nie otwiera przerwy`() {
        watchdog.watch(setOf("A"), states("A" to DEVICE_STATE_DISCONNECTED, "B" to DEVICE_STATE_CONNECTED))
        now = 1_000
        assertFalse(watchdog.onStates(states("A" to DEVICE_STATE_DISCONNECTED, "B" to DEVICE_STATE_DISCONNECTED)))
        assertTrue(watchdog.activeOutages.isEmpty())
        assertTrue(attempts.isEmpty())
    }

    @Test
    fun `wyjatek przy probie polaczenia nie przerywa pilnowania`() {
        val failing = ConnectionWatchdog(nowMs = { now }, connect = { error("Bluetooth disabled") })
        failing.watch(setOf("A"), states("A" to DEVICE_STATE_CONNECTED))
        failing.onStates(states("A" to DEVICE_STATE_DISCONNECTED))
        assertEquals(1, failing.activeOutages.single().attempts)
    }
}
