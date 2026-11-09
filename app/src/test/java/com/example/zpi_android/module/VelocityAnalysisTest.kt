package com.example.zpi_android.module

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.simulation.SimulatedMotionGenerator
import com.example.zpi_android.data.simulation.SimulatedSide
import com.example.zpi_android.data.simulation.SimulationProfile
import com.example.zpi_android.domain.module.modules.motion.velocity.TimedVelocity
import com.example.zpi_android.domain.module.modules.motion.velocity.VelocityAnalysis
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prędkość serii liczona po jej końcu z surowych próbek (zweryfikowane na symulatorze). */
class VelocityAnalysisTest {

    private val profile = SimulationProfile.SYMMETRIC.copy(amplitudeVariationPercent = 0)

    private fun samples(side: SimulatedSide, deviceId: String, seconds: Int = 15): List<ImuData> {
        val generator = SimulatedMotionGenerator(profile, side, deviceSeed = deviceId.hashCode().toLong())
        return (0 until seconds * 1_000_000L step 10_000L).map { t ->
            val raw = generator.sampleAt(t)
            ImuData(
                deviceId, t and 0xFFFF_FFFFL, 5_000_000L + t, 100,
                SimulatedMotionGenerator.ACCEL_RANGE_RAW, SimulatedMotionGenerator.GYRO_RANGE_RAW,
                raw.accelX, raw.accelY, raw.accelZ, raw.gyroX, raw.gyroY, raw.gyroZ,
            )
        }
    }

    /** Okno n-tego powtórzenia (ms od pierwszej próbki) – z parametrów profilu. */
    private fun repWindow(n: Int): LongRange {
        val start = profile.leadInMs + (n - 1L) * (profile.repDurationMs + profile.restBetweenRepsMs)
        return start..(start + profile.repDurationMs)
    }

    /** Prawda symulacji: średnia prędkość w górę i szczyt powtórzenia [n]. */
    private fun truth(n: Int): Pair<Double, Double> {
        val generator = SimulatedMotionGenerator(profile, SimulatedSide.LEFT, 1)
        val window = repWindow(n)
        val velocities = (window.first until window.last step 1).map { ms -> generator.momentAt(ms * 1_000).velocityMs.toDouble() }
        val concentric = velocities.filter { it > VelocityAnalysis.CONCENTRIC_MIN_MS }
        return concentric.average() to velocities.max()
    }

    @Test
    fun `srednia predkosc w gore i szczyt powtorzen zgadzaja sie z prawda`() {
        val series = VelocityAnalysis.track(samples(SimulatedSide.LEFT, "L"))
        for (n in 1..4) {
            val window = repWindow(n)
            val rep = VelocityAnalysis.repVelocity(series, window.first, window.last)!!
            val (trueMean, truePeak) = truth(n)
            assertEquals("powt. $n – średnia", trueMean, rep.meanConcentricMs!!, trueMean * 0.03)
            assertEquals("powt. $n – szczyt", truePeak, rep.peakMs, truePeak * 0.03)
        }
    }

    @Test
    fun `granice z licznika powtorzen przesuniete - srednia sie nie zmienia`() {
        // Licznik zaczyna powtórzenie po przekroczeniu progu (~150 ms za późno), a jego czas liczy się od innej
        // pierwszej próbki (rozgrzewka) – faza w górę wyznaczana z prędkości nie może od tego zależeć.
        val series = VelocityAnalysis.track(samples(SimulatedSide.LEFT, "L"))
        for (n in 1..4) {
            val window = repWindow(n)
            val (trueMean, _) = truth(n)
            val late = VelocityAnalysis.repVelocity(series, window.first + 150, window.last)!!
            val shifted = VelocityAnalysis.repVelocity(series, window.first - 250, window.last - 250)!!
            assertEquals("powt. $n – start za późno", trueMean, late.meanConcentricMs!!, trueMean * 0.03)
            assertEquals("powt. $n – przesunięte okno", trueMean, shifted.meanConcentricMs!!, trueMean * 0.03)
        }
    }

    @Test
    fun `dwa moduly - wynik to srednia modulow`() {
        val series = VelocityAnalysis.track(samples(SimulatedSide.LEFT, "L") + samples(SimulatedSide.RIGHT, "R"))
        assertEquals(setOf("L", "R"), series.keys)
        val window = repWindow(2)
        val both = VelocityAnalysis.repVelocity(series, window.first, window.last)!!
        val left = VelocityAnalysis.repVelocity(mapOf("L" to series.getValue("L")), window.first, window.last)!!
        val right = VelocityAnalysis.repVelocity(mapOf("R" to series.getValue("R")), window.first, window.last)!!
        assertEquals((left.peakMs + right.peakMs) / 2, both.peakMs, 1e-9)
    }

    @Test
    fun `kalibracja na starcie nie jest liczona jako wiarygodna`() {
        val series = VelocityAnalysis.track(samples(SimulatedSide.LEFT, "L", seconds = 2)).getValue("L")
        assertFalse(series.first().reliable)
        assertTrue(series.last().reliable)
    }

    @Test
    fun `przebieg ma znak - w gore dodatni, w dol ujemny - i dlugosc serii`() {
        val series = VelocityAnalysis.track(samples(SimulatedSide.LEFT, "L"))
        val trace = VelocityAnalysis.trace(series)
        assertTrue(abs(trace.size - 150) <= 1) // 15 s po 100 ms
        assertTrue(trace.max() > 1.0f)
        assertTrue(trace.min() < -1.0f)
        assertEquals(0f, trace[5], 0.01f) // bezruch na starcie
    }

    @Test
    fun `brak wiarygodnych danych w oknie - brak wyniku powtorzenia`() {
        val unreliable = mapOf("L" to listOf(TimedVelocity(100, 0.8, reliable = false), TimedVelocity(200, 0.9, reliable = false)))
        assertNull(VelocityAnalysis.repVelocity(unreliable, 0, 1_000))
        assertNull(VelocityAnalysis.peak(unreliable))
    }
}
