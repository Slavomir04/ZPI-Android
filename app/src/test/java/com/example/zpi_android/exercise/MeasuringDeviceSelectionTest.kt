package com.example.zpi_android.exercise

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.ui.common.AppRoutes
import com.example.zpi_android.ui.exercise.setup.ShakeDetector
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wybór modułu pomiarowego: rozpoznawanie potrząśnięcia i trasa treningu z wybranym modułem. */
class MeasuringDeviceSelectionTest {

    /** Próbka w skali ±4 g (kod 1, 8192 LSB/g) z przyspieszeniem [g] wzdłuż osi Z. */
    private fun sample(deviceId: String, timeMs: Long, gZ: Double, gX: Double = 0.0) = ImuData(
        deviceId = deviceId,
        controllerTimestampUs = timeMs * 1_000,
        receptionTimestampUs = timeMs * 1_000,
        refreshHz = 66,
        accelRangeRaw = 1,
        gyroRangeRaw = 1,
        accelX = (gX * 8_192).roundToInt().toShort(),
        accelY = 0,
        accelZ = (gZ * 8_192).roundToInt().toShort(),
        gyroX = 0,
        gyroY = 0,
        gyroZ = 0,
    )

    /** Strumień ~66 Hz przez [durationMs]: grawitacja w Z plus sinusoidalne „potrząsanie” w X o amplitudzie [shakeG]. */
    private fun stream(deviceId: String, startMs: Long, durationMs: Long, shakeG: Double): List<ImuData> =
        (0 until durationMs / 15).map { n ->
            val t = startMs + n * 15
            sample(deviceId, t, gZ = 1.0, gX = shakeG * sin(2 * PI * 4.0 * (t - startMs) / 1_000.0))
        }

    @Test
    fun `bezruch i delikatne przelozenie modulu to nie potrzasniecie`() {
        val detector = ShakeDetector()
        val still = stream("A", 0, 3_000, shakeG = 0.0)
        val gentle = stream("A", 3_000, 2_000, shakeG = 0.4) // ‖a‖ ≈ √(1 + 0,16) → odchylenie ≤ 0,08 g
        assertTrue((still + gentle).mapNotNull(detector::onSample).isEmpty())
    }

    @Test
    fun `energiczne potrzasniecie wskazuje modul raz na potrzasniecie`() {
        val detector = ShakeDetector()
        val calm = stream("B", 0, 1_000, shakeG = 0.0)
        val shake = stream("A", 0, 1_000, shakeG = 2.5) // ‖a‖ do ~2,7 g → odchylenie do ~1,7 g
        // Przeplatamy moduły jak w prawdziwym strumieniu BLE.
        val detected = (calm zip shake).flatMap { (b, a) -> listOf(b, a) }.mapNotNull(detector::onSample)
        assertEquals("tylko potrząsany moduł, jedno zgłoszenie mimo ciągłego ruchu (przerwa 1,5 s)", listOf("A"), detected)
    }

    @Test
    fun `nieznany zakres akcelerometru jest pomijany`() {
        val detector = ShakeDetector()
        val unknownRange = stream("A", 0, 1_000, shakeG = 2.5).map { it.copy(accelRangeRaw = -1) }
        assertNull(unknownRange.firstNotNullOfOrNull(detector::onSample))
    }

    @Test
    fun `trasa treningu z modulem pomiarowym`() {
        assertEquals(
            "exercise_session/T?measure=D4%3A8A%3AFC%3A12%3A3F%3AA1",
            AppRoutes.exerciseSession("T", assignment = null, measuringDeviceId = "D4:8A:FC:12:3F:A1"),
        )
        // Dotychczasowe adresy bez zmian.
        assertEquals("exercise_session/P", AppRoutes.exerciseSession("P"))
        val assignment = SideAssignment("L", "R", SideAssignment.Method.SHAKE)
        assertEquals("exercise_session/S?left=L&right=R&sideMethod=SHAKE", AppRoutes.exerciseSession("S", assignment))
    }

    @Test
    fun `odchylenie od 1 g nie zalezy od orientacji modulu`() {
        val detector = ShakeDetector()
        // Moduł obrócony o 60° – grawitacja rozłożona na dwie osie, długość nadal 1 g.
        val tilted = (0 until 200).map { n ->
            sample("A", n * 15L, gZ = cos(PI / 3), gX = sin(PI / 3))
        }
        assertTrue(tilted.mapNotNull(detector::onSample).isEmpty())
    }
}
