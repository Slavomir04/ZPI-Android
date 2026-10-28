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
 * Moduł jest lekko przechylony (lewy i prawy w przeciwne strony), więc grawitacja rozkłada się na dwie osie
 * jak na prawdziwej ręce. Do akcelerometru dochodzi szum, a w trakcie ruchu żyroskop pokazuje obrót.
 *
 * Wartości są w formacie surowych rejestrów BMI270 (tak jak wysyła firmware `main.c`):
 * akcelerometr ±8 g = 4096 LSB/g, żyroskop ±2000 °/s = 16,384 LSB/(°/s).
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
        /** Prędkość obrotu w osi X, °/s (bez szumu). */
        val rotationDps: Float,
    )

    /**
     * Próbka w jednostkach surowych, jak w pakiecie z czujnika.
     *
     * @property accelX przyspieszenie w osi X (LSB, 4096 LSB/g)
     * @property accelY przyspieszenie w osi Y (LSB, 4096 LSB/g)
     * @property accelZ przyspieszenie w osi Z (LSB, 4096 LSB/g)
     * @property gyroX prędkość kątowa w osi X (LSB, 16,384 LSB/(°/s))
     * @property gyroY prędkość kątowa w osi Y (LSB, 16,384 LSB/(°/s))
     * @property gyroZ prędkość kątowa w osi Z (LSB, 16,384 LSB/(°/s))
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

    private val tiltRad = (if (side == SimulatedSide.LEFT) TILT_DEGREES else -TILT_DEGREES) * PI / 180.0
    private val gravityY = sin(tiltRad).toFloat()
    private val gravityZ = cos(tiltRad).toFloat()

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

        val progress = inner.toFloat() / repUs
        val amplitude = repAmplitude(repNumber) * sideFactor
        // Dwie fazy po pół powtórzenia: w górę (+) i w dół (−); w każdej a = A·sin(2π·postęp fazy).
        val direction = if (progress < 0.5f) 1.0 else -1.0
        val phaseAngle = 2.0 * PI * ((progress * 2f) % 1f)
        val halfRepSeconds = repUs / 2 / 1_000_000.0
        val acceleration = direction * amplitude * sin(phaseAngle)
        val velocity = direction * amplitude * halfRepSeconds / (2.0 * PI) * (1.0 - cos(phaseAngle))
        return Moment(
            phase = Phase.REP,
            repNumber = repNumber,
            repProgress = progress,
            linearAccelerationMs2 = acceleration.toFloat(),
            velocityMs = velocity.toFloat(),
            // Ramię obraca się w trakcie ruchu – prędkość kątowa proporcjonalna do prędkości liniowej.
            rotationDps = (velocity * ROTATION_DPS_PER_MS).toFloat(),
        )
    }

    /** Szczytowe przyspieszenie liniowe danego powtórzenia po stronie silniejszej (wspólne dla obu stron). */
    fun repAmplitude(repNumber: Int): Float {
        val variation = profile.amplitudeVariationPercent / 100f * uniformSigned(mix(profile.seed, repNumber.toLong(), SALT_AMPLITUDE))
        return profile.amplitudeMs2 * (1f + variation)
    }

    /** Surowa próbka IMU w chwili [timelineUs] osi czasu symulacji (µs). */
    fun sampleAt(timelineUs: Long): RawSample {
        val moment = momentAt(timelineUs)
        // Ruch w osi pionowej świata = wzdłuż grawitacji, więc oba wektory się sumują.
        val vertical = GRAVITY + moment.linearAccelerationMs2
        fun accelNoise(axis: Long) = profile.noiseMs2 * gaussian(mix(deviceSeed, timelineUs, axis))
        val ax = accelNoise(1)
        val ay = vertical * gravityY + accelNoise(2)
        val az = vertical * gravityZ + accelNoise(3)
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
        /** Skala akcelerometru przy zakresie ±8 g (LSB/g). */
        const val ACCEL_LSB_PER_G = 4096f
        /** Skala żyroskopu przy zakresie ±2000 °/s (LSB/(°/s)). */
        const val GYRO_LSB_PER_DPS = 16.384f
        private const val TILT_DEGREES = 12.0
        private const val ROTATION_DPS_PER_MS = 60.0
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
