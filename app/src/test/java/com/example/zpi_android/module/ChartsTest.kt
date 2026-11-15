package com.example.zpi_android.module

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.simulation.SimulatedMotionGenerator
import com.example.zpi_android.data.simulation.SimulatedSide
import com.example.zpi_android.data.simulation.SimulationProfile
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.module.charts.ChartSimplifier
import com.example.zpi_android.domain.module.charts.SetChartsBuilder
import com.example.zpi_android.domain.module.modules.motion.velocity.VelocityAnalysis
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uproszczanie przebiegów (RDP) i wykresy serii zapisywane w DATA. */
class ChartsTest {

    /** Wartość linii łamanej przez zachowane punkty w chwili [t] (tak rysuje ją wykres). */
    private fun interpolate(times: LongArray, values: FloatArray, kept: IntArray, t: Long): Double {
        val next = kept.indexOfFirst { times[it] >= t }.coerceAtLeast(1)
        val a = kept[next - 1]
        val b = kept[next]
        val fraction = if (times[b] == times[a]) 0.0 else (t - times[a]).toDouble() / (times[b] - times[a])
        return values[a] + (values[b] - values[a]) * fraction
    }

    @Test
    fun `prosta linia to dwa punkty`() {
        val times = LongArray(300) { it * 10L }
        val flat = FloatArray(300) { 0.5f }
        val ramp = FloatArray(300) { it * 0.01f }
        assertEquals(listOf(0, 299), ChartSimplifier.keepIndices(times, listOf(flat), listOf(0.01f)).toList())
        assertEquals(listOf(0, 299), ChartSimplifier.keepIndices(times, listOf(ramp), listOf(0.01f)).toList())
    }

    @Test
    fun `uproszczony przebieg nie odbiega od oryginalu o wiecej niz epsilon, a szczyt zostaje`() {
        val times = LongArray(2_000) { it * 10L }
        // Pauza (płasko), potem szybkie zmiany – jak powtórzenia po bezruchu.
        val values = FloatArray(2_000) { i -> if (i < 800) 0f else (sin((i - 800) / 40.0) * 1.2).toFloat() }
        val epsilon = 0.02f
        val kept = ChartSimplifier.keepIndices(times, listOf(values), listOf(epsilon))
        assertTrue("za mało uproszczone: ${kept.size}", kept.size < 400)
        val maxError = times.indices.maxOf { abs(interpolate(times, values, kept, times[it]) - values[it]) }
        assertTrue("błąd $maxError", maxError <= epsilon + 1e-6)
        // Na płaskim odcinku (pauza) prawie nic, w ruchu gęsto.
        assertTrue(kept.count { it < 800 } <= 2)
        val peakIndex = values.indices.maxBy { values[it] }
        assertTrue("szczyt ${values[peakIndex]}", kept.any { abs(values[it] - values[peakIndex]) < epsilon })
    }

    @Test
    fun `limit punktow zwieksza epsilon zamiast przekroczyc limit`() {
        val times = LongArray(5_000) { it * 10L }
        val noisy = FloatArray(5_000) { i -> if (i % 2 == 0) 1f else -1f }
        val kept = ChartSimplifier.simplify(times, listOf(noisy), listOf(0.01f), maxPoints = 300)
        assertTrue(kept.size <= 300)
        assertEquals(0, kept.first())
        assertEquals(4_999, kept.last())
    }

    @Test
    fun `dwie serie upraszczane razem maja wspolne chwile i kazda trzyma epsilon`() {
        val times = LongArray(1_000) { it * 10L }
        val left = FloatArray(1_000) { i -> if (i in 200..260) 3f else 0f }
        val right = FloatArray(1_000) { i -> if (i in 600..640) 2f else 0f }
        val kept = ChartSimplifier.keepIndices(times, listOf(left, right), listOf(0.1f, 0.1f))
        listOf(left, right).forEach { values ->
            val maxError = times.indices.maxOf { abs(interpolate(times, values, kept, times[it]) - values[it]) }
            assertTrue(maxError <= 0.1 + 1e-6)
        }
    }

    private fun simulatedSet(seconds: Int, side: SimulatedSide = SimulatedSide.LEFT, id: String = "L", hz: Int = 100): List<ImuData> {
        val generator = SimulatedMotionGenerator(SimulationProfile.SYMMETRIC, side, deviceSeed = 5)
        val stepUs = 1_000_000L / hz
        return (0 until seconds * 1_000_000L step stepUs).map { t ->
            val raw = generator.sampleAt(t)
            ImuData(
                id, t and 0xFFFF_FFFFL, 1_000_000L + t, hz, SimulatedMotionGenerator.ACCEL_RANGE_RAW, SimulatedMotionGenerator.GYRO_RANGE_RAW,
                raw.accelX, raw.accelY, raw.accelZ, raw.gyroX, raw.gyroY, raw.gyroZ,
            )
        }
    }

    @Test
    fun `wykresy serii - dużo mniej punktow niz probek, od startu zegara serii`() {
        val samples = simulatedSet(seconds = 30)
        val velocity = VelocityAnalysis.track(samples)
        val charts = SetChartsBuilder.build(
            setNumber = 1, samples = samples, velocity = velocity, sides = null,
            calibrationOffsetMs = 1_000, includeAcceleration = true,
        )
        val v = charts.velocity!!
        val a = charts.acceleration!!
        assertTrue(v.isDrawable && a.isDrawable)
        assertTrue("prędkość: ${v.timesMs.size} punktów z ${samples.size} próbek", v.timesMs.size in 20..SetChartsBuilder.MAX_POINTS)
        assertTrue("przyspieszenie: ${a.timesMs.size}", a.timesMs.size in 20..SetChartsBuilder.MAX_POINTS)
        // Kalibracja ucięta: czas od 0, a koniec ≈ długość serii minus kalibracja.
        assertTrue(v.timesMs.first() >= 0 && v.timesMs.first() < 100)
        assertTrue(v.timesMs.last() in 28_500..29_000)
        assertTrue(v.timesMs.zipWithNext().all { (x, y) -> y > x })
        // Prędkość ma znak: w górę i w dół.
        val values = v.valuesOf(ChartKeys.VELOCITY)!!
        assertTrue(values.max() > 0.8f && values.min() < -0.8f)
        // Szczyt prędkości z wykresu zgadza się ze szczytem z analizy (w granicach błędu uproszczenia + przedziału).
        val analysisPeak = VelocityAnalysis.peak(velocity)!!
        assertTrue("wykres ${values.max()} vs analiza $analysisPeak", abs(values.max() - analysisPeak) < 0.08)
    }

    @Test
    fun `symetria - lewe i prawe przyspieszenie na wspolnej osi czasu`() {
        val samples = simulatedSet(seconds = 12, SimulatedSide.LEFT, "L") + simulatedSet(seconds = 12, SimulatedSide.RIGHT, "P")
        val charts = SetChartsBuilder.build(
            setNumber = 2, samples = samples, velocity = null,
            sides = SideAssignment(leftDeviceId = "L", rightDeviceId = "P", method = SideAssignment.Method.MANUAL),
            calibrationOffsetMs = 0, includeAcceleration = true,
        )
        val a = charts.acceleration!!
        assertTrue(a.isDrawable)
        assertEquals(listOf(ChartKeys.LEFT, ChartKeys.RIGHT), a.series.map { it.key })
        assertEquals(null, charts.velocity)
    }

    @Test
    fun `wykresy po zapisie i odczycie bez zmian, a JSON jest maly`() {
        val samples = simulatedSet(seconds = 30)
        val set = SetChartsBuilder.build(1, samples, VelocityAnalysis.track(samples), null, 0, includeAcceleration = true)
        val charts = ExerciseCharts().withSet(set).withSet(set.copy(setNumber = 2))
        // Ta sama konfiguracja co PowerSyncDataCodec.
        val json = Json { ignoreUnknownKeys = false; isLenient = false; coerceInputValues = false; allowSpecialFloatingPointValues = false }
        val text = json.encodeToString(ExerciseCharts.serializer(), charts)
        assertEquals(charts, json.decodeFromString(ExerciseCharts.serializer(), text))
        // Dwie 30-sekundowe serie: kilkanaście kB zamiast ~1,4 MB surowych próbek w JSON.
        assertTrue("rozmiar ${text.length} B", text.length < 40_000)
        assertEquals(listOf(1, 2), charts.sets.map { it.setNumber })
    }
}
