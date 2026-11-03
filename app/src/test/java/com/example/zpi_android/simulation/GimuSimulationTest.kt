package com.example.zpi_android.simulation

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.ble.BluetoothAvailability
import com.example.zpi_android.data.ble.CompositeSensorManager
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.data.ble.IBluetoothStateMonitor
import com.example.zpi_android.data.ble.RefreshRateController
import com.example.zpi_android.data.simulation.SimulatedGimuHub
import com.example.zpi_android.data.simulation.SimulatedMotionGenerator
import com.example.zpi_android.data.simulation.SimulatedSide
import com.example.zpi_android.data.simulation.SimulationProfile
import com.example.zpi_android.data.simulation.isSimulatedDeviceId
import com.example.zpi_android.domain.module.IModule
import com.example.zpi_android.domain.module.movement.DynamicsModule
import com.example.zpi_android.domain.module.movement.RepCounterModule
import com.example.zpi_android.domain.module.timing.DeviceClockAligner
import com.example.zpi_android.ui.deviceconnection.StreamMeter
import java.util.Collections
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testy symulatora GIMU i warstwy łączącej BLE z symulatorem (czysty JVM, bez emulatora).
 */
class GimuSimulationTest {

    private fun offline(profile: SimulationProfile, side: SimulatedSide, seconds: Int, seed: Long = 1): List<ImuData> {
        val generator = SimulatedMotionGenerator(profile, side, seed)
        return (0 until seconds * 100).mapNotNull { n ->
            val t = n * 10_000L
            if (generator.isPacketLost(t)) {
                null
            } else {
                val r = generator.sampleAt(t)
                ImuData("SIM-T", t, t, 100, 2, 3, r.accelX, r.accelY, r.accelZ, r.gyroX, r.gyroY, r.gyroZ)
            }
        }
    }

    private fun <S> feed(module: IModule<ImuData, S>, samples: List<ImuData>): S {
        var state = module.getState()
        samples.chunked(3).forEach { state = module.update(it) }
        return state
    }

    private fun linear(s: ImuData): Float {
        val m = sqrt(s.accelX.toFloat() * s.accelX + s.accelY.toFloat() * s.accelY + s.accelZ.toFloat() * s.accelZ) / 4096f * 9.80665f
        return abs(m - 9.80665f)
    }

    @Test
    fun `generator jest powtarzalny`() {
        val p = SimulationProfile.SYMMETRIC
        assertEquals(offline(p, SimulatedSide.LEFT, 10), offline(p, SimulatedSide.LEFT, 10))
        assertNotEquals(offline(p, SimulatedSide.LEFT, 10, seed = 1), offline(p, SimulatedSide.LEFT, 10, seed = 2))
    }

    @Test
    fun `licznik powtorzen zgadza sie z prawda symulacji dla kazdego profilu`() {
        for (profile in SimulationProfile.PRESETS) for (side in SimulatedSide.entries) {
            val truth = SimulatedMotionGenerator(profile, side, 1).momentAt(45_000_000L)
                .let { if (it.phase == SimulatedMotionGenerator.Phase.REP) it.repNumber - 1 else it.repNumber }
            val counted = feed(RepCounterModule(), offline(profile, side, 45)).count
            assertTrue("${profile.name}/${side.shortLabel}: $counted vs $truth", abs(counted - truth) <= 1)
        }
    }

    @Test
    fun `asymetria 85 procent daje stosunek szczytow 0,85`() {
        val p = SimulationProfile.ASYMMETRIC_RIGHT
        val left = feed(DynamicsModule(), offline(p, SimulatedSide.LEFT, 25)).peakAcceleration
        val right = feed(DynamicsModule(), offline(p, SimulatedSide.RIGHT, 25)).peakAcceleration
        assertEquals(0.85f, left / right, 0.03f)
        assertEquals(SimulatedSide.RIGHT, p.expectedDominantSide)
    }

    @Test
    fun `slaby zasieg gubi okolo 10 procent pakietow`() {
        val g = SimulatedMotionGenerator(SimulationProfile.WEAK_SIGNAL, SimulatedSide.LEFT, 5)
        val lost = (0 until 20_000).count { g.isPacketLost(it * 10_000L) }
        assertTrue("$lost", lost in 1_700..2_300)
    }

    @Test
    fun `aligner wiaze czas dwoch modulow mimo roznych zegarow i opoznien BLE`() {
        val aligner = DeviceClockAligner()
        val random = java.util.Random(3)
        val phoneStart = 5_000_000_000L
        var onsetL = 0L
        var onsetR = 0L
        for (n in 0 until 1_000) {
            val trueTime = phoneStart + n * 10_000L
            // zegary modułów: różne punkty startu (L tuż przed przekręceniem licznika 32-bit), opóźnienie 5–40 ms
            val left = ImuData("SIM-01", ((1L shl 32) - 2_000_000L + n * 10_000L) and 0xFFFFFFFFL, trueTime + 5_000 + random.nextInt(35_000), 100, 2, 3, 0, 0, 4096, 0, 0, 0)
            val right = ImuData("SIM-02", 777_000_000L + n * 10_000L, trueTime + 5_000 + random.nextInt(35_000), 100, 2, 3, 0, 0, 4096, 0, 0, 0)
            val l = aligner.alignedTimeMicros(left)
            val r = aligner.alignedTimeMicros(right)
            if (n == 999) { onsetL = l; onsetR = r }
        }
        assertTrue("różnica ${(onsetL - onsetR) / 1000.0} ms", abs(onsetL - onsetR) < 3_000)
    }

    @Test
    fun `StreamMeter liczy czestotliwosc i straty`() {
        val meter = StreamMeter()
        var ts = 0L
        for (i in 0 until 100) {
            ts += if (i % 10 == 9) 20_000 else 10_000 // co 10. pakiet zgubiony
            meter.record(ImuData("A", ts, 0, 100, 0, 0, 0, 0, 0, 0, 0, 0), nowMs = 1_000L + i * 10)
        }
        val stats = meter.snapshot(nowMs = 1_995).getValue("A")
        assertEquals(100, stats.samplesPerSecond)
        assertEquals(9, stats.lossPercent)
    }

    @Test
    fun `kontroler czestotliwosci ponawia najwyzej 5 razy co 2 s`() {
        var now = 0L
        val calls = mutableListOf<Long>()
        val controller = RefreshRateController(targetHz = 100, nowMillis = { now }) { _, _ -> calls += now }
        while (now < 20_000) {
            controller.onSample(ImuData("A", now * 1_000, 0, 10, 0, 0, 0, 0, 0, 0, 0, 0))
            now += 100
        }
        assertEquals(listOf(0L, 2_000L, 4_000L, 6_000L, 8_000L), calls)
        controller.forget("A")
        controller.onSample(ImuData("A", 0, 0, 10, 0, 0, 0, 0, 0, 0, 0, 0))
        assertEquals(6, calls.size)
    }

    @Test
    fun `dwa symulowane moduly nadaja 100 Hz przez CompositeSensorManager`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val hub = SimulatedGimuHub(scope, isEnabled = true, nowMicros = { System.nanoTime() / 1_000 })
        val bluetooth = object : IBluetoothStateMonitor {
            override val availability = MutableStateFlow(BluetoothAvailability.OFF)
            override fun hasPermissions() = false
            override fun refresh() = Unit
        }
        val composite = CompositeSensorManager({ error("BLE nie powinno powstać") }, bluetooth, hub, scope, warn = { _, _ -> })
        val ids = listOf(hub.addDevice()!!, hub.addDevice()!!)
        assertTrue(ids.all(::isSimulatedDeviceId))

        val received = Collections.synchronizedList(ArrayList<ImuData>())
        val job = scope.launch { composite.imuDataFlow.collect { received += it } }
        ids.forEach(composite::connect)
        delay(1_500)
        assertTrue(ids.all { composite.connectionStatesFlow.replayCache.last()[it] == DeviceConnectionState.DEVICE_STATE_CONNECTED })
        received.clear()
        delay(2_000)
        val perDevice = synchronized(received) { received.groupingBy { it.deviceId }.eachCount() }
        ids.forEach { id -> assertTrue("$id: ${perDevice[id]}", (perDevice[id] ?: 0) in 170..230) }

        composite.disconnectAll()
        delay(200)
        received.clear()
        delay(500)
        assertTrue(received.isEmpty())

        job.cancel()
        scope.cancel()
    }

    @Test
    fun `symulator wylaczony flaga nie dodaje urzadzen`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        assertNull(SimulatedGimuHub(scope, isEnabled = false, nowMicros = { 0L }).addDevice())
        scope.cancel()
    }
}
