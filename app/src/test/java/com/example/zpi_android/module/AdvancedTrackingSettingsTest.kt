package com.example.zpi_android.module

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.simulation.SimulatedMotionGenerator
import com.example.zpi_android.data.simulation.SimulatedSide
import com.example.zpi_android.data.simulation.SimulationProfile
import com.example.zpi_android.domain.exercise.AdvancedTrackingSettings
import com.example.zpi_android.domain.exercise.ExerciseStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.module.IModule
import com.example.zpi_android.domain.module.modules.motion.velocity.VelocityTrackerSettings
import com.example.zpi_android.domain.module.movement.PauseModule
import com.example.zpi_android.domain.module.movement.RepCounterModule
import com.example.zpi_android.domain.module.pauseModule
import com.example.zpi_android.domain.module.repCounterModule
import com.example.zpi_android.domain.module.velocityTrackerSettings
import com.example.zpi_android.ui.exercise.advanced.ADVANCED_SLIDERS
import com.example.zpi_android.ui.exercise.advanced.withSlider
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ustawienia zaawansowane: domyślne nie zmieniają zachowania modułów, wartości są zawsze spójne,
 * a szablony bez ustawień zaawansowanych czytają się jak dotąd.
 */
class AdvancedTrackingSettingsTest {

    /** Ta sama konfiguracja co PowerSyncDataCodec (zapis sekwencji szablonu w bazie). */
    private val dbJson = Json {
        ignoreUnknownKeys = false
        isLenient = false
        coerceInputValues = false
        allowSpecialFloatingPointValues = false
    }

    private fun samples(profile: SimulationProfile, seconds: Int): List<ImuData> {
        val generator = SimulatedMotionGenerator(profile, SimulatedSide.LEFT, 11)
        val out = ArrayList<ImuData>()
        for (n in 0 until seconds * 100) {
            val t = n * 10_000L
            if (!generator.isPacketLost(t)) {
                val r = generator.sampleAt(t)
                out += ImuData(
                    "L", t and 0xFFFFFFFFL, t, 100, SimulatedMotionGenerator.ACCEL_RANGE_RAW, SimulatedMotionGenerator.GYRO_RANGE_RAW,
                    r.accelX, r.accelY, r.accelZ, r.gyroX, r.gyroY, r.gyroZ,
                )
            }
        }
        return out
    }

    private fun <S> feed(module: IModule<ImuData, S>, samples: List<ImuData>): S {
        var state = module.getState()
        samples.chunked(4).forEach { state = module.update(it) }
        return state
    }

    @Test
    fun `domyslne ustawienia daja ten sam licznik powtorzen i pauzy co dotad`() {
        val defaults = AdvancedTrackingSettings()
        listOf(SimulationProfile.SYMMETRIC, SimulationProfile.SLOW_WITH_PAUSES).forEach { profile ->
            val data = samples(profile, 30)
            assertEquals(profile.name, feed(RepCounterModule(), data), feed(defaults.repCounterModule(), data))
            assertEquals(profile.name, feed(PauseModule(), data), feed(defaults.pauseModule(), data))
        }
    }

    @Test
    fun `domyslne ustawienia daja domyslny tracker predkosci`() {
        val mapped = AdvancedTrackingSettings().velocityTrackerSettings()
        val defaults = VelocityTrackerSettings()
        assertEquals(defaults.stillAccelerationToleranceMs2, mapped.stillAccelerationToleranceMs2, 1e-6)
        assertEquals(defaults.copy(stillAccelerationToleranceMs2 = mapped.stillAccelerationToleranceMs2), mapped)
    }

    @Test
    fun `prog startu ruchu zawsze nad tolerancja bezruchu`() {
        val raw = AdvancedTrackingSettings(stillnessToleranceMs2 = 1.5f, repStartThresholdMs2 = 0.5f)
        val fixed = raw.coerced()
        assertTrue(fixed.repStartThresholdMs2 >= fixed.stillnessToleranceMs2 + AdvancedTrackingSettings.MIN_THRESHOLD_GAP - 1e-4f)
        // Wartości spoza zakresów suwaków są przycinane.
        val wild = AdvancedTrackingSettings(stillnessRotationDps = 100f, velocityUncertaintyLimitMs = 0f).coerced()
        assertEquals(AdvancedTrackingSettings.STILLNESS_ROTATION_RANGE.endInclusive, wild.stillnessRotationDps)
        assertEquals(AdvancedTrackingSettings.VELOCITY_LIMIT_RANGE.start, wild.velocityUncertaintyLimitMs)
    }

    @Test
    fun `domyslne wartosci mieszcza sie w zakresach suwakow`() {
        val defaults = AdvancedTrackingSettings()
        assertEquals(defaults, defaults.coerced())
        assertTrue(defaults.isDefault)
        assertEquals(0, defaults.changedCount)
        ADVANCED_SLIDERS.forEach { slider ->
            assertTrue(slider.key, slider.get(defaults) in slider.range)
        }
    }

    @Test
    fun `suwak zmienia jedna wartosc i liczy zmiany`() {
        val changed = AdvancedTrackingSettings().withSlider("stillnessTolerance", 0.9f)
        assertEquals(0.9f, changed.stillnessToleranceMs2)
        assertFalse(changed.isDefault)
        assertEquals(1, changed.changedCount)
        // Szum Floata z suwaka nie liczy się jako zmiana.
        assertTrue(changed.withSlider("stillnessTolerance", 0.6000001f).isDefault)
    }

    @Test
    fun `szablon bez ustawien zaawansowanych czyta sie jak dotad`() {
        val old = TrackingSettingsStep(repCounting = true)
        val json = dbJson.encodeToString<List<ExerciseStep>>(listOf(old))
        assertFalse("domyślne nie trafiają do JSON-a: $json", json.contains("advanced"))
        val decoded = dbJson.decodeFromString<List<ExerciseStep>>(json).single() as TrackingSettingsStep
        assertNull(decoded.advanced)
        assertEquals(AdvancedTrackingSettings(), decoded.effectiveAdvanced)
    }

    @Test
    fun `zmienione ustawienia zapisuja sie i wracaja`() {
        val step = TrackingSettingsStep(advanced = AdvancedTrackingSettings(repStartThresholdMs2 = 3.0f))
        val json = dbJson.encodeToString<List<ExerciseStep>>(listOf(step))
        val decoded = dbJson.decodeFromString<List<ExerciseStep>>(json).single() as TrackingSettingsStep
        assertEquals(3.0f, decoded.effectiveAdvanced.repStartThresholdMs2)
        assertEquals(AdvancedTrackingSettings().stillnessToleranceMs2, decoded.effectiveAdvanced.stillnessToleranceMs2)
    }

    @Test
    fun `wyzszy prog startu liczy mniej albo tyle samo powtorzen`() {
        val data = samples(SimulationProfile.SYMMETRIC, 30)
        val normal = feed(AdvancedTrackingSettings().repCounterModule(), data).count
        val strict = feed(AdvancedTrackingSettings(repStartThresholdMs2 = 6f).coerced().repCounterModule(), data).count
        assertTrue("normal=$normal strict=$strict", normal > 0 && strict <= normal)
    }
}
