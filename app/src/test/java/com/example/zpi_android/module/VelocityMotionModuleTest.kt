package com.example.zpi_android.module

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.simulation.SimulatedMotionGenerator
import com.example.zpi_android.data.simulation.SimulatedMotionGenerator.Phase
import com.example.zpi_android.data.simulation.SimulatedSide
import com.example.zpi_android.data.simulation.SimulationProfile
import com.example.zpi_android.domain.module.ImuLowPassFilter
import com.example.zpi_android.domain.module.modules.motion.DeviceMotionState
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import com.example.zpi_android.domain.module.modules.motion.velocity.VelocityMotionModule
import com.example.zpi_android.domain.module.modules.motion.velocity.VelocityTrackerSettings
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tracker prędkości na danych z symulatora, który zna „prawdziwą” prędkość ([SimulatedMotionGenerator.Moment.velocityMs]).
 *
 * **Zweryfikowane tylko na symulatorze** – testy na nagraniach z modułu zamocowanego na sztandze dojdą później
 * (patrz Documentation/Notatki/instrukcja-nagrywania-probek.md).
 */
class VelocityMotionModuleTest {

    private val profile = SimulationProfile.SYMMETRIC.copy(amplitudeVariationPercent = 0)
    private val generator = SimulatedMotionGenerator(profile, SimulatedSide.LEFT, deviceSeed = 7)

    /** Jedna próbka z prawdą symulacji. */
    private data class Step(val timelineUs: Long, val sample: ImuData, val moment: SimulatedMotionGenerator.Moment)

    /**
     * Strumień próbek z symulatora.
     *
     * @param hz częstotliwość próbek
     * @param controllerOffsetUs przesunięcie zegara modułu (do testu przepełnienia 32 bit)
     * @param skip przedziały osi czasu (µs) bez próbek – zgubione dane
     */
    private fun stream(
        seconds: Int,
        hz: Int = 100,
        controllerOffsetUs: Long = 0,
        skip: List<LongRange> = emptyList(),
    ): List<Step> {
        val stepUs = 1_000_000L / hz
        return (0 until seconds * 1_000_000L step stepUs)
            .filter { t -> skip.none { t in it } }
            .map { t ->
                val raw = generator.sampleAt(t)
                val sample = ImuData(
                    deviceId = ID,
                    controllerTimestampUs = (controllerOffsetUs + t) and 0xFFFF_FFFFL,
                    receptionTimestampUs = 10_000_000L + t,
                    refreshHz = hz,
                    accelRangeRaw = SimulatedMotionGenerator.ACCEL_RANGE_RAW,
                    gyroRangeRaw = SimulatedMotionGenerator.GYRO_RANGE_RAW,
                    accelX = raw.accelX, accelY = raw.accelY, accelZ = raw.accelZ,
                    gyroX = raw.gyroX, gyroY = raw.gyroY, gyroZ = raw.gyroZ,
                )
                Step(t, sample, generator.momentAt(t))
            }
    }

    /** Przepuszcza strumień przez filtr 5 Hz z ModuleService, tak jak w aplikacji. */
    private fun List<Step>.lowPassed(): List<Step> {
        val filter = ImuLowPassFilter()
        return map { it.copy(sample = filter(listOf(it.sample)).single()) }
    }

    /** Wynik trackera po każdej próbce (podawanej pojedynczo). */
    private fun track(steps: List<Step>, module: VelocityMotionModule = VelocityMotionModule()): List<Pair<Step, DeviceMotionState>> =
        steps.map { step -> step to module.update(listOf(step.sample)).devices.getValue(ID) }

    /** Błąd prędkości szczytowej w górę dla każdego powtórzenia (ułamek). */
    private fun peakErrors(results: List<Pair<Step, DeviceMotionState>>, fromUs: Long = 0): List<Double> =
        results.filter { (step, _) -> step.moment.phase == Phase.REP && step.timelineUs >= fromUs }
            .groupBy { (step, _) -> step.moment.repNumber }
            .values
            .map { rep ->
                val truePeak = rep.maxOf { (step, _) -> step.moment.velocityMs.toDouble() }
                val estimatedPeak = rep.maxOf { (_, state) -> state.velZ }
                abs(estimatedPeak - truePeak) / truePeak
            }

    private fun repErrors(results: List<Pair<Step, DeviceMotionState>>, fromUs: Long = 0): List<Double> =
        results.filter { (step, _) -> step.moment.phase == Phase.REP && step.timelineUs >= fromUs }
            .map { (step, state) -> abs(state.velZ - step.moment.velocityMs) }

    @Test
    fun `kalibruje sie w bezruchu na starcie`() {
        val results = track(stream(seconds = 2))
        assertEquals(MotionStatus.INITIALIZING, results.first().second.estimationStatus)
        // Bezruch trwa 1,5 s, kalibracja 0,5 s → przed pierwszym powtórzeniem moduł jest gotowy.
        val beforeFirstRep = results.last { (step, _) -> step.moment.phase == Phase.STILL }.second
        assertEquals(MotionStatus.STATIONARY, beforeFirstRep.estimationStatus)
    }

    @Test
    fun `predkosc pionowa zgadza sie z prawda symulatora - 100 Hz`() {
        val results = track(stream(seconds = 30))
        val errors = repErrors(results)
        assertTrue("maks. błąd ${errors.max()} m/s", errors.max() < 0.06)
        assertTrue("błąd szczytu ${peakErrors(results).max()}", peakErrors(results).max() < 0.03)
        // W górę dodatnia: szczyt w fazie koncentrycznej jest dodatni, w ekscentrycznej ujemny.
        assertTrue(results.maxOf { it.second.velZ } > 1.0)
        assertTrue(results.minOf { it.second.velZ } < -1.0)
    }

    @Test
    fun `predkosc z filtrem 5 Hz i 66 Hz jak w aplikacji - szczyty w granicach 5 procent`() {
        val results = track(stream(seconds = 30, hz = 66).lowPassed())
        // Filtr opóźnia sygnał (~30 ms), więc chwilowy błąd jest większy, ale szczyty prędkości się zgadzają.
        assertTrue("błąd szczytu ${peakErrors(results).max()}", peakErrors(results).max() < 0.05)
        assertTrue("średni błąd ${repErrors(results).average()}", repErrors(results).average() < 0.12)
    }

    @Test
    fun `w pauzach predkosc wraca do zera i status to STATIONARY`() {
        val results = track(stream(seconds = 30))
        val rests = results.filter { (step, _) -> step.moment.phase == Phase.REST || step.moment.phase == Phase.PAUSE }
        assertTrue(rests.all { (_, state) -> abs(state.velZ) <= 0.05 })
        // Długa pauza po serii: po pierwszych 0,5 s cały czas bezruch.
        val pauseStartUs = (profile.leadInMs + (profile.repDurationMs + profile.restBetweenRepsMs) * profile.repsPerSet) * 1_000L
        val settledPause = results.filter { (step, _) -> step.moment.phase == Phase.PAUSE && step.timelineUs > pauseStartUs + 500_000 }
        assertTrue(settledPause.isNotEmpty())
        assertTrue(settledPause.all { (_, state) -> state.estimationStatus == MotionStatus.STATIONARY && state.velZ == 0.0 })
    }

    @Test
    fun `przerwa w danych - INTERRUPTED, powrot w najblizszym bezruchu, dalej poprawnie`() {
        // Zgubiona 1 s w trakcie 2. powtórzenia (powt. 1: 1,5–3,5 s, przerwa, powt. 2: 3,9–5,9 s).
        val results = track(stream(seconds = 20, skip = listOf(4_200_000L until 5_200_000L)))
        val afterGap = results.first { (step, _) -> step.timelineUs >= 5_200_000 }.second
        assertEquals(MotionStatus.INTERRUPTED, afterGap.estimationStatus)
        assertEquals(0.0, afterGap.velZ, 0.0)

        val nextRest = results.first { (step, _) -> step.timelineUs > 5_900_000 && step.moment.phase == Phase.REST && step.timelineUs > 6_150_000 }.second
        assertEquals(MotionStatus.STATIONARY, nextRest.estimationStatus)
        assertTrue("po powrocie maks. błąd ${repErrors(results, fromUs = 6_300_000).max()}", repErrors(results, fromUs = 6_300_000).max() < 0.06)
    }

    @Test
    fun `za duza niepewnosc - UNRELIABLE, a w pauzie powrot`() {
        val strict = VelocityMotionModule(VelocityTrackerSettings(maxVelocityUncertaintyMs = 0.3))
        val results = track(stream(seconds = 8), strict)
        val unreliable = results.filter { it.second.estimationStatus == MotionStatus.UNRELIABLE }
        assertTrue("limit 0,3 m/s musi zostać przekroczony w trakcie 2-sekundowego powtórzenia", unreliable.isNotEmpty())
        assertTrue(unreliable.all { it.second.velZ == 0.0 })
        val lastUnreliableUs = unreliable.last().first.timelineUs
        assertTrue(
            "po UNRELIABLE moduł wraca do bezruchu",
            results.any { (step, state) -> step.timelineUs > lastUnreliableUs && state.estimationStatus == MotionStatus.STATIONARY },
        )
    }

    @Test
    fun `zerowanie z zewnatrz - predkosc 0 i wyjscie z UNRELIABLE bez czekania na bezruch`() {
        val strict = VelocityMotionModule(VelocityTrackerSettings(maxVelocityUncertaintyMs = 0.3))
        val steps = stream(seconds = 8)
        var forcedAtUs: Long? = null
        val results = steps.map { step ->
            val state = strict.update(listOf(step.sample)).devices.getValue(ID)
            if (forcedAtUs == null && state.estimationStatus == MotionStatus.UNRELIABLE) {
                strict.zeroVelocityUpdate()
                forcedAtUs = step.timelineUs
                step to strict.getState().devices.getValue(ID)
            } else step to state
        }
        val forced = results.first { it.first.timelineUs == forcedAtUs }.second
        assertEquals(MotionStatus.STATIONARY, forced.estimationStatus)
        assertEquals(0.0, forced.velZ, 0.0)
        // Zaraz po zerowaniu tracker liczy dalej (TRACKING), a nie czeka w UNRELIABLE na bezruch.
        val next = results.first { it.first.timelineUs > forcedAtUs!! }.second
        assertTrue(next.estimationStatus == MotionStatus.TRACKING || next.estimationStatus == MotionStatus.STATIONARY)
    }

    @Test
    fun `zerowanie z zewnatrz przed kalibracja nic nie robi, kalibracja od nowa wraca do INITIALIZING`() {
        val module = VelocityMotionModule()
        val steps = stream(seconds = 3)
        module.update(listOf(steps.first().sample))
        module.zeroVelocityUpdate()
        assertEquals(MotionStatus.INITIALIZING, module.getState().devices.getValue(ID).estimationStatus)

        steps.drop(1).forEach { module.update(listOf(it.sample)) }
        assertTrue(module.getState().devices.getValue(ID).estimationStatus != MotionStatus.INITIALIZING)
        module.calibrate()
        assertEquals(MotionStatus.INITIALIZING, module.getState().devices.getValue(ID).estimationStatus)
        assertEquals(0.0, module.getState().devices.getValue(ID).velZ, 0.0)
    }

    @Test
    fun `przepelnienie zegara modulu nie przerywa sledzenia`() {
        // Zegar modułu przekręca się (2³² µs) w środku nagrania – w trakcie 3. powtórzenia.
        val results = track(stream(seconds = 15, controllerOffsetUs = 0x1_0000_0000L - 8_000_000L))
        assertTrue(results.none { it.second.estimationStatus == MotionStatus.INTERRUPTED })
        assertTrue(repErrors(results).max() < 0.06)
    }

    @Test
    fun `paczkowanie - kilka probek z tym samym czasem odbioru i w zlej kolejnosci`() {
        val module = VelocityMotionModule()
        val steps = stream(seconds = 15)
        val results = ArrayList<Pair<Step, DeviceMotionState>>()
        // Po 3 pomiary w „pakiecie”: wspólny czas odbioru, kolejność odwrócona.
        for (batch in steps.chunked(3)) {
            val reception = batch.last().sample.receptionTimestampUs
            val packet = batch.map { it.sample.copy(receptionTimestampUs = reception) }.reversed()
            val state = module.update(packet).devices.getValue(ID)
            results += batch.last() to state
        }
        assertTrue("błąd szczytu ${peakErrors(results).max()}", peakErrors(results).max() < 0.03)
    }

    @Test
    fun `restart modulu - zegar od zera po przerwie - przerwa i powrot`() {
        val module = VelocityMotionModule()
        val before = stream(seconds = 3)
        before.forEach { module.update(listOf(it.sample)) }
        // Moduł wyłączony na 1 s i włączony: zegar modułu znów od 0, czas odbioru idzie dalej.
        val after = stream(seconds = 3).map { step ->
            step.copy(sample = step.sample.copy(receptionTimestampUs = step.sample.receptionTimestampUs + 4_000_000L))
        }
        val firstAfter = module.update(listOf(after.first().sample)).devices.getValue(ID)
        assertEquals(MotionStatus.INTERRUPTED, firstAfter.estimationStatus)
        // Nowy „lead-in” 1,5 s bezruchu wystarcza na powrót.
        val settled = after.drop(1).map { module.update(listOf(it.sample)).devices.getValue(ID) }[100]
        assertEquals(MotionStatus.STATIONARY, settled.estimationStatus)
    }

    @Test
    fun `nasycenie czujnika przerywa sledzenie`() {
        val module = VelocityMotionModule()
        val steps = stream(seconds = 3)
        steps.forEach { module.update(listOf(it.sample)) }
        val saturated = steps.last().sample.copy(
            controllerTimestampUs = steps.last().sample.controllerTimestampUs + 10_000,
            receptionTimestampUs = steps.last().sample.receptionTimestampUs + 10_000,
            accelZ = Short.MAX_VALUE,
        )
        assertEquals(MotionStatus.INTERRUPTED, module.update(listOf(saturated)).devices.getValue(ID).estimationStatus)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `martwa strefa wieksza niz prog bezruchu jest odrzucana`() {
        VelocityTrackerSettings(accelerationDeadbandMs2 = 0.5, stillAccelerationToleranceMs2 = 0.35)
    }

    private companion object {
        const val ID = "SIM-01"
    }
}
