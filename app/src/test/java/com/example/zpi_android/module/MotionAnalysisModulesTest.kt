package com.example.zpi_android.module

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.simulation.SimulatedMotionGenerator
import com.example.zpi_android.data.simulation.SimulatedSide
import com.example.zpi_android.data.simulation.SimulationProfile
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.module.IModule
import com.example.zpi_android.domain.module.movement.AccelerationTrace
import com.example.zpi_android.domain.module.movement.PauseModule
import com.example.zpi_android.domain.module.movement.RepCounterModule
import com.example.zpi_android.domain.module.movement.SideDynamicsModule
import com.example.zpi_android.domain.module.symmetry.TestSymmetryModule
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Moduły analizy na danych z symulatora (lewy i prawy moduł z różnymi zegarami, przeplecione w czasie). */
class MotionAnalysisModulesTest {

    private fun pair(profile: SimulationProfile, seconds: Int): List<ImuData> {
        val left = SimulatedMotionGenerator(profile, SimulatedSide.LEFT, 11)
        val right = SimulatedMotionGenerator(profile, SimulatedSide.RIGHT, 22)
        val out = ArrayList<ImuData>()
        for (n in 0 until seconds * 100) {
            val t = n * 10_000L
            listOf(Triple("L", left, 3_000_000_000L), Triple("R", right, 123_000L)).forEach { (id, g, offset) ->
                if (!g.isPacketLost(t)) g.sampleAt(t).let { r -> out += ImuData(id, (offset + t) and 0xFFFFFFFFL, t, 100, SimulatedMotionGenerator.ACCEL_RANGE_RAW, SimulatedMotionGenerator.GYRO_RANGE_RAW, r.accelX, r.accelY, r.accelZ, r.gyroX, r.gyroY, r.gyroZ) }
            }
        }
        return out
    }

    private fun <S> feed(module: IModule<ImuData, S>, samples: List<ImuData>): S {
        var state = module.getState()
        samples.chunked(4).forEach { state = module.update(it) }
        return state
    }

    private val sides = SideAssignment("L", "R", SideAssignment.Method.MANUAL)

    @Test
    fun `symetria 85 procent z przewaga prawej`() {
        val state = feed(TestSymmetryModule(sides), pair(SimulationProfile.ASYMMETRIC_RIGHT, 30))
        assertTrue(state.reps.size >= 8)
        assertTrue(state.reps.all { abs(it.symmetryPercent - 85) <= 4 && it.dominantSide == BodySide.RIGHT })
        assertTrue(state.isTestResult)
    }

    @Test
    fun `symetria 70 procent z przewaga lewej mimo opoznienia prawej strony`() {
        val state = feed(TestSymmetryModule(sides), pair(SimulationProfile.ASYMMETRIC_LEFT, 30))
        assertTrue(state.reps.all { abs(it.symmetryPercent - 70) <= 4 && it.dominantSide == BodySide.LEFT })
    }

    @Test
    fun `jeden modul to brak wynikow symetrii`() {
        val state = feed(TestSymmetryModule(sides), pair(SimulationProfile.SYMMETRIC, 20).filter { it.deviceId == "L" })
        assertTrue(state.reps.isEmpty())
    }

    @Test
    fun `lista powtorzen zgodna z licznikiem`() {
        val state = feed(RepCounterModule(), pair(SimulationProfile.SYMMETRIC, 30).filter { it.deviceId == "L" })
        assertEquals(state.count, state.reps.size)
        assertEquals((1..state.count).toList(), state.reps.map { it.number })
        assertTrue(state.reps.first().startOffsetMs in 1_200..1_800)
    }

    @Test
    fun `restart zegara modulu nie zatrzymuje liczenia`() {
        val one = pair(SimulationProfile.SYMMETRIC, 12).filter { it.deviceId == "L" }
        val once = feed(RepCounterModule(), one).count
        val twice = feed(RepCounterModule(), one + one).count
        assertTrue("raz=$once dwa=$twice", twice in 2 * once..2 * once + 1)
    }

    @Test
    fun `pauzy z poczatkiem i dlugoscia`() {
        val state = feed(PauseModule(), pair(SimulationProfile.SLOW_WITH_PAUSES, 70).filter { it.deviceId == "L" })
        assertEquals(2, state.pauses.size)
        assertTrue(state.pauses.all { it.durationMs in 11_500..13_500 })
    }

    @Test
    fun `dynamika stron i przebieg`() {
        val samples = pair(SimulationProfile.ASYMMETRIC_RIGHT, 15)
        val sidesState = feed(SideDynamicsModule(sides), samples)
        assertEquals(0.85f, sidesState.peakLeft / sidesState.peakRight, 0.05f)
        val trace = AccelerationTrace.build(samples)
        assertTrue(trace.values.all { it.size in 149..151 })
    }
}
