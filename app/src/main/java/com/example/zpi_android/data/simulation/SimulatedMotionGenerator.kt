package com.example.zpi_android.data.simulation

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Deterministyczny generator próbek IMU jednego symulowanego modułu.
 *
 * To czysta funkcja czasu: [sampleAt] dla tego samego profilu, strony i chwili zwraca zawsze to samo.
 * Czas to „oś czasu symulacji” w µs, wspólna dla wszystkich symulowanych modułów. Dzięki temu lewy i prawy
 * moduł robią powtórzenia równocześnie i da się je porównać po znacznikach czasu.
 *
 * Przebieg: [SimulationProfile.leadInMs] bezruchu, potem cyklicznie [SimulationProfile.repsPerSet] powtórzeń
 * i długa pauza. Każde powtórzenie to ruch w górę (faza koncentryczna) i powrót w dół (ekscentryczna):
 * w każdej fazie ciało najpierw przyspiesza, potem hamuje (jeden okres sinusa przyspieszenia), więc
 * prędkość wraca do zera na górze i na dole, a przyspieszenie nie ma skoków – jak w prawdziwym ćwiczeniu.
 *
 * Fizyka jest spójna, żeby algorytmy całkujące (prędkość z przyspieszenia, orientacja z żyroskopu)
 * dostawały dane, które dają się poprawnie scałkować:
 * - ruch odbywa się w pionie świata, więc akcelerometr mierzy siłę właściwą `g + a` skierowaną w górę;
 * - moduł obraca się wokół własnej osi X proporcjonalnie do przemieszczenia ([ROTATION_DEG_PER_M]),
 *   więc żyroskop X to pochodna tego kąta, a wektor siły właściwej w osiach czujnika obraca się razem z nim
 *   (kąt = przechylenie spoczynkowe + obrót z ruchu);
 * - [Moment] niesie „prawdę” symulacji: prędkość, przemieszczenie i kąt – do porównań w testach.
 *
 * Wartości są w formacie surowych rejestrów BMI270, z tymi samymi zakresami co firmware (`main_doxygen.c`):
 * akcelerometr ±4 g = 8192 LSB/g (kod 1), żyroskop ±1000 °/s = 32,768 LSB/(°/s) (kod 1).
 */
class SimulatedMotionGenerator(
    /** Profil ruchu. */
    val profile: SimulationProfile,
    /** Strona ciała modułu – decyduje o amplitudzie i kierunku przechylenia. */
    val side: SimulatedSide,
    private val deviceSeed: Long,
) {
    /** Faza przebiegu: bezruch na starcie, powtórzenie, krótki bezruch w serii, długa pauza po serii. */
    enum class Phase { STILL, REP, REST, PAUSE }

    /** Stan ruchu w danej chwili – „prawda” symulacji, przydatna w testach modułów analizy. */
    data class Moment(
        /** Faza przebiegu w tej chwili. */
        val phase: Phase,
        /** Numer bieżącego (REP) albo ostatnio zakończonego powtórzenia, liczony od 1; 0 = jeszcze żadnego. */
        val repNumber: Int,
        /** Postęp bieżącego powtórzenia 0..1 (tylko dla REP). */
        val repProgress: Float,
        /** Przyspieszenie liniowe w osi ruchu, m/s² (bez grawitacji i szumu). */
        val linearAccelerationMs2: Float,
        /** Prędkość w osi ruchu, m/s (dodatnia = w górę). */
        val velocityMs: Float,
        /** Prędkość obrotu w osi X, °/s (bez szumu) – pochodna [rotationDeg]. */
        val rotationDps: Float,
        /** Przemieszczenie w górę od pozycji startowej powtórzenia, m (0 na dole). */
        val displacementM: Float = 0f,
        /** Obrót wokół osi X wynikający z ruchu, ° (0 na dole); bez przechylenia spoczynkowego. */
        val rotationDeg: Float = 0f,
    )

    /**
     * Próbka w jednostkach surowych, jak w pakiecie z czujnika.
     *
     * @property accelX przyspieszenie w osi X (LSB, [ACCEL_LSB_PER_G] LSB/g)
     * @property accelY przyspieszenie w osi Y (LSB, [ACCEL_LSB_PER_G] LSB/g)
     * @property accelZ przyspieszenie w osi Z (LSB, [ACCEL_LSB_PER_G] LSB/g)
     * @property gyroX prędkość kątowa w osi X (LSB, [GYRO_LSB_PER_DPS] LSB/(°/s))
     * @property gyroY prędkość kątowa w osi Y (LSB, [GYRO_LSB_PER_DPS] LSB/(°/s))
     * @property gyroZ prędkość kątowa w osi Z (LSB, [GYRO_LSB_PER_DPS] LSB/(°/s))
     */
    data class RawSample(val accelX: Short, val accelY: Short, val accelZ: Short, val gyroX: Short, val gyroY: Short, val gyroZ: Short)

    private val leadInUs = profile.leadInMs * 1_000L
    private val repUs = profile.repDurationMs * 1_000L
    private val repSlotUs = repUs + profile.restBetweenRepsMs * 1_000L
    private val repsBlockUs = repSlotUs * profile.repsPerSet
    private val cycleUs = repsBlockUs + profile.pauseBetweenSetsMs * 1_000L
    private val lagUs = if (side == SimulatedSide.RIGHT) profile.rightSideLagMs * 1_000L else 0L

    /** Mnożnik amplitudy tej strony: 1 dla silniejszej, symmetryPercent/100 dla słabszej. */
    val sideFactor: Float =
        if (profile.symmetryPercent >= 100 || side == profile.dominantSide) 1f else profile.symmetryPercent / 100f

    /** Przechylenie spoczynkowe wokół osi X (lewy i prawy w przeciwne strony), °. */
    private val restTiltDegrees = if (side == SimulatedSide.LEFT) TILT_DEGREES else -TILT_DEGREES

    /** Stan ruchu w chwili [timelineUs] osi czasu symulacji (µs). */
    fun momentAt(timelineUs: Long): Moment {
        val t = timelineUs - lagUs - leadInUs
        if (t < 0) return Moment(Phase.STILL, 0, 0f, 0f, 0f, 0f)
        val cycle = t / cycleUs
        val position = t % cycleUs
        val repsBefore = (cycle * profile.repsPerSet).toInt()
        if (position >= repsBlockUs) return Moment(Phase.PAUSE, repsBefore + profile.repsPerSet, 0f, 0f, 0f, 0f)

        val repInCycle = (position / repSlotUs).toInt()
        val inner = position % repSlotUs
        val repNumber = repsBefore + repInCycle + 1
        if (inner >= repUs) return Moment(Phase.REST, repNumber, 0f, 0f, 0f, 0f)

        val progress = inner.toDouble() / repUs
        val amplitude = repAmplitude(repNumber) * sideFactor.toDouble()
        // Dwie fazy po pół powtórzenia: w górę (+) i w dół (−); w każdej a = A·sin(2π·postęp fazy).
        val goingUp = progress < 0.5
        val direction = if (goingUp) 1.0 else -1.0
        val phaseProgress = (progress * 2.0) % 1.0
        val phaseAngle = 2.0 * PI * phaseProgress
        val halfRepSeconds = repUs / 2 / 1_000_000.0
        val tau = phaseProgress * halfRepSeconds
        val scale = amplitude * halfRepSeconds / (2.0 * PI)

        val acceleration = direction * amplitude * sin(phaseAngle)
        // v = ∫a dt, zero na początku fazy:  v = A·T/(2π)·(1 − cos φ)
        val velocity = direction * scale * (1.0 - cos(phaseAngle))
        // x = ∫v dt:  w górę rośnie od 0 do A·T²/(2π), w dół maleje z powrotem do 0.
        val phaseDistance = scale * (tau - halfRepSeconds / (2.0 * PI) * sin(phaseAngle))
        val topDisplacement = amplitude * halfRepSeconds * halfRepSeconds / (2.0 * PI)
        val displacement = if (goingUp) phaseDistance else topDisplacement - phaseDistance

        return Moment(
            phase = Phase.REP,
            repNumber = repNumber,
            repProgress = progress.toFloat(),
            linearAccelerationMs2 = acceleration.toFloat(),
            velocityMs = velocity.toFloat(),
            // Kąt ∝ przemieszczenie, więc prędkość kątowa ∝ prędkość liniowa (spójnie z kątem).
            rotationDps = (velocity * ROTATION_DEG_PER_M).toFloat(),
            displacementM = displacement.toFloat(),
            rotationDeg = (displacement * ROTATION_DEG_PER_M).toFloat(),
        )
    }

    /** Szczytowe przyspieszenie liniowe danego powtórzenia po stronie silniejszej (wspólne dla obu stron). */
    fun repAmplitude(repNumber: Int): Float {
        val variation = profile.amplitudeVariationPercent / 100f * uniformSigned(mix(profile.seed, repNumber.toLong(), SALT_AMPLITUDE))
        return profile.amplitudeMs2 * (1f + variation)
    }

    /**
     * Kąt wokół osi X między osią Z czujnika a pionem w chwili [moment], °:
     * przechylenie spoczynkowe plus obrót wynikający z ruchu.
     */
    fun tiltDegreesAt(moment: Moment): Double = restTiltDegrees + moment.rotationDeg

    /** Surowa próbka IMU w chwili [timelineUs] osi czasu symulacji (µs). */
    fun sampleAt(timelineUs: Long): RawSample {
        val moment = momentAt(timelineUs)
        // Siła właściwa w pionie świata: grawitacja (odczyt +1 g w spoczynku) plus przyspieszenie ruchu.
        val specificForce = GRAVITY + moment.linearAccelerationMs2
        // W osiach czujnika ten pionowy wektor jest obrócony o bieżący kąt wokół osi X.
        val angle = tiltDegreesAt(moment) * PI / 180.0
        fun accelNoise(axis: Long) = profile.noiseMs2 * gaussian(mix(deviceSeed, timelineUs, axis))
        val ax = accelNoise(1)
        val ay = specificForce * sin(angle).toFloat() + accelNoise(2)
        val az = specificForce * cos(angle).toFloat() + accelNoise(3)
        fun gyroNoise(axis: Long) = GYRO_NOISE_DPS * gaussian(mix(deviceSeed, timelineUs, axis))
        return RawSample(
            accelX = (ax / GRAVITY * ACCEL_LSB_PER_G).toRaw(),
            accelY = (ay / GRAVITY * ACCEL_LSB_PER_G).toRaw(),
            accelZ = (az / GRAVITY * ACCEL_LSB_PER_G).toRaw(),
            gyroX = ((moment.rotationDps + gyroNoise(4)) * GYRO_LSB_PER_DPS).toRaw(),
            gyroY = (gyroNoise(5) * GYRO_LSB_PER_DPS).toRaw(),
            gyroZ = (gyroNoise(6) * GYRO_LSB_PER_DPS).toRaw(),
        )
    }

    /** Czy pakiet z tej chwili „zginął” po drodze (symulacja słabego zasięgu). */
    fun isPacketLost(timelineUs: Long): Boolean =
        profile.packetLossPercent > 0 && Math.floorMod(mix(deviceSeed, timelineUs, SALT_LOSS), 100L) < profile.packetLossPercent

    private fun Float.toRaw(): Short = roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    /** Stałe fizyczne i skale czujnika BMI270. */
    companion object {
        /** Przyspieszenie ziemskie (m/s²). */
        const val GRAVITY = 9.80665f
        /** Kod rejestru zakresu akcelerometru BMI270 dla ±4 g – tak ustawia firmware. */
        const val ACCEL_RANGE_RAW = 1
        /** Kod rejestru zakresu żyroskopu BMI270 dla ±1000 °/s – tak ustawia firmware. */
        const val GYRO_RANGE_RAW = 1
        /** Skala akcelerometru przy zakresie ±4 g (LSB/g). */
        const val ACCEL_LSB_PER_G = 8192f
        /** Skala żyroskopu przy zakresie ±1000 °/s (LSB/(°/s)). */
        const val GYRO_LSB_PER_DPS = 32.768f
        /** Obrót modułu wokół osi X na metr przemieszczenia w pionie (° / m). */
        const val ROTATION_DEG_PER_M = 20.0
        private const val TILT_DEGREES = 12.0
        private const val GYRO_NOISE_DPS = 0.3f
        private const val SALT_AMPLITUDE = 0x41L
        private const val SALT_LOSS = 0x10_55L

        /** SplitMix64 – szybki, dobrze mieszający skrót; daje powtarzalny „los” bez stanu. */
        internal fun mix(a: Long, b: Long, c: Long): Long {
            var z = a * -0x61c8864680b583ebL + b * 0x632BE59BD9B4E019L + c * -0x4b47d5b1a0b2e1e5L
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }

        /** Liczba z przedziału [-1, 1). */
        private fun uniformSigned(hash: Long): Float = ((hash ushr 11).toDouble() / (1L shl 53).toDouble() * 2.0 - 1.0).toFloat()

        /** Przybliżenie rozkładu normalnego N(0,1): suma 4 liczb jednostajnych z jednego skrótu. */
        private fun gaussian(hash: Long): Float {
            var sum = 0f
            for (i in 0 until 4) sum += ((hash ushr (i * 16)) and 0xFFFF).toFloat() / 65_536f
            return (sum - 2f) * sqrt(3f)
        }
    }
}
