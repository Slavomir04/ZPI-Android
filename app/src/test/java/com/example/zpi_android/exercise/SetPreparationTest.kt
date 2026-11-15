package com.example.zpi_android.exercise

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.exercise.ExerciseStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.ui.exercise.editor.coerceToCountdownOption
import com.example.zpi_android.ui.exercise.session.SetPreparation
import com.example.zpi_android.ui.exercise.session.SetPreparation.Event
import com.example.zpi_android.ui.exercise.session.SetPreparation.Stage
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Odliczanie przed serią i kalibracja w bezruchu. */
class SetPreparationTest {

    private val device = "M1"

    /** Próbka w zakresach z firmware (±4 g → 8192 LSB/g, ±1000 °/s → 32,768 LSB/(°/s)). */
    private fun sample(still: Boolean, deviceId: String = device) = ImuData(
        deviceId = deviceId,
        controllerTimestampUs = 0,
        receptionTimestampUs = 0,
        refreshHz = 100,
        accelRangeRaw = 1,
        gyroRangeRaw = 1,
        accelX = 0, accelY = if (still) -8192 else -12_000, accelZ = 0,
        gyroX = 0, gyroY = 0, gyroZ = if (still) 30 else 3_000,
    )

    /** Podaje bezruch co 10 ms od [fromMs] do [toMs] i zbiera zdarzenia (próbki + upływ czasu). */
    private fun SetPreparation.feedStill(fromMs: Long, toMs: Long, deviceIds: List<String> = listOf(device)): List<Event> {
        val events = ArrayList<Event>()
        var t = fromMs
        while (t <= toMs) {
            deviceIds.forEach { events += onSample(sample(still = true, deviceId = it), t) }
            events += tick(t)
            t += 10
        }
        return events
    }

    @Test
    fun `bez odliczania kalibracja zaczyna sie od razu`() {
        val preparation = SetPreparation(countdownSeconds = 0, deviceIds = setOf(device))
        assertEquals(listOf(Event.CalibrationStarted), preparation.start(0))
        assertEquals(Stage.CALIBRATION, preparation.stage)
    }

    @Test
    fun `odliczanie pika w ostatnich trzech sekundach i przechodzi w kalibracje`() {
        val preparation = SetPreparation(countdownSeconds = 5, deviceIds = setOf(device))
        val events = ArrayList<Event>()
        events += preparation.start(0)
        var t = 0L
        while (t <= 5_000) {
            events += preparation.tick(t)
            t += 50
        }
        assertEquals(
            listOf(Event.CountdownTick(3), Event.CountdownTick(2), Event.CountdownTick(1), Event.CalibrationStarted),
            events,
        )
    }

    @Test
    fun `pominiecie odliczania od razu zaczyna kalibracje`() {
        val preparation = SetPreparation(countdownSeconds = 10, deviceIds = setOf(device))
        preparation.start(0)
        assertEquals(listOf(Event.CalibrationStarted), preparation.skipCountdown(1_200))
        assertEquals(Stage.CALIBRATION, preparation.stage)
        assertEquals(0L, preparation.snapshot().countdownRemainingMs)
    }

    @Test
    fun `kalibracja konczy sie po czasie bezruchu`() {
        val preparation = SetPreparation(countdownSeconds = 0, deviceIds = setOf(device), calibrationMillis = 2_000)
        preparation.start(0)
        val events = preparation.feedStill(0, 1_900)
        assertTrue(events.none { it == Event.CalibrationDone })
        assertEquals(0.95f, preparation.snapshot().calibrationProgress, 0.01f)
        assertEquals(listOf(Event.CalibrationDone), preparation.feedStill(1_910, 2_100).filter { it == Event.CalibrationDone })
        assertEquals(Stage.DONE, preparation.stage)
    }

    @Test
    fun `ruch zaczyna kalibracje od nowa`() {
        val preparation = SetPreparation(countdownSeconds = 0, deviceIds = setOf(device), calibrationMillis = 2_000)
        preparation.start(0)
        preparation.feedStill(0, 1_500)
        assertEquals(listOf(Event.CalibrationRestarted), preparation.onSample(sample(still = false), 1_510))
        assertEquals(0f, preparation.snapshot().calibrationProgress, 0.001f)
        assertEquals(1, preparation.snapshot().restarts)
        // Pełne 2 s bezruchu dopiero od chwili ruchu.
        assertTrue(preparation.feedStill(1_520, 3_400).none { it == Event.CalibrationDone })
        assertTrue(preparation.feedStill(3_410, 3_600).contains(Event.CalibrationDone))
    }

    @Test
    fun `bez danych z modulu kalibracja stoi`() {
        val preparation = SetPreparation(countdownSeconds = 0, deviceIds = setOf(device, "M2"), calibrationMillis = 1_000)
        preparation.start(0)
        // Nadaje tylko jeden z dwóch modułów – czas się nie liczy.
        val events = preparation.feedStill(0, 3_000)
        assertTrue(events.none { it == Event.CalibrationDone })
        assertTrue(preparation.snapshot().waitingForData)
        // Gdy oba nadają, kalibracja rusza od nowa i się kończy.
        assertTrue(preparation.feedStill(3_010, 4_200, deviceIds = listOf(device, "M2")).contains(Event.CalibrationDone))
    }

    @Test
    fun `probki innych modulow i nieznany zakres sa ignorowane`() {
        val preparation = SetPreparation(countdownSeconds = 0, deviceIds = setOf(device), calibrationMillis = 1_000)
        preparation.start(0)
        preparation.feedStill(0, 600)
        assertEquals(emptyList<Event>(), preparation.onSample(sample(still = false, deviceId = "INNY"), 610))
        assertEquals(emptyList<Event>(), preparation.onSample(sample(still = false).copy(accelRangeRaw = -1), 620))
        assertTrue(preparation.feedStill(630, 1_100).contains(Event.CalibrationDone))
    }

    @Test
    fun `szablon bez odliczania zapisuje sie jak dotad, z odliczaniem wraca bez zmian`() {
        // Ta sama konfiguracja co PowerSyncDataCodec (ścisły odczyt).
        val json = Json { ignoreUnknownKeys = false; isLenient = false; coerceInputValues = false }
        val plain = json.encodeToString<List<ExerciseStep>>(listOf(TrackingSettingsStep()))
        assertFalse(plain, plain.contains("prepCountdownSeconds") || plain.contains("preparationSounds"))

        val withCountdown = TrackingSettingsStep(prepCountdownSeconds = 10, preparationSounds = false)
        val decoded = json.decodeFromString<List<ExerciseStep>>(json.encodeToString<List<ExerciseStep>>(listOf(withCountdown)))
        assertEquals(withCountdown, decoded.single())
    }

    @Test
    fun `nietypowy czas odliczania z JSON-a trafia na najblizsza opcje`() {
        assertEquals(0, (-3).coerceToCountdownOption())
        assertEquals(5, 6.coerceToCountdownOption())
        assertEquals(15, 60.coerceToCountdownOption())
    }
}
