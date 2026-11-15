package com.example.zpi_android.domain.module.modules.motion.velocity

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.motion.DeviceMotionState
import com.example.zpi_android.domain.module.modules.motion.IMotionModule
import com.example.zpi_android.domain.module.modules.motion.MotionState
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import com.example.zpi_android.domain.module.modules.motion.impl.MotionVector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Szacowanie prędkości modułu z IMU – implementacja [IMotionModule] nastawiona na prędkość pionową sztangi.
 *
 * **Układ odniesienia.** Po kalibracji (bezruch na starcie) oś Z układu odniesienia wskazuje **w górę**
 * (przeciwnie do grawitacji), a X i Y leżą poziomo. W [DeviceMotionState]:
 * `velZ` = prędkość pionowa (w górę dodatnia), `velX`/`velY` = poziome; `accX..Z` = przyspieszenie liniowe
 * (bez grawitacji) w tych samych osiach.
 *
 * **Jak liczy (dla każdego modułu osobno):**
 * 1. `INITIALIZING` – czeka na [VelocityTrackerSettings.calibrationDurationSeconds] bezruchu: uśrednia
 *    kierunek grawitacji i dryf żyroskopu, ustawia orientację tak, żeby grawitacja była w osi −Z.
 * 2. Każda próbka: orientacja z całkowania żyroskopu, przyspieszenie obrócone do układu odniesienia,
 *    odjęta grawitacja → przyspieszenie liniowe → całka trapezami = prędkość (`TRACKING`).
 * 3. Bezruch (długość wektora przyspieszenia ≈ g i mała prędkość kątowa) przez [VelocityTrackerSettings.stillDurationSeconds]
 *    → **ZUPT**: prędkość = 0, niepewność = 0, korekta przechyłu i dryfu żyroskopu (`STATIONARY`).
 *    Krótki bezruch zeruje tylko, gdy szacowana prędkość jest już mała ([VelocityTrackerSettings.zeroVelocityGateMs]),
 *    długi ([VelocityTrackerSettings.longStillDurationSeconds]) – zawsze.
 * 4. Niepewność prędkości rośnie w ruchu; po przekroczeniu limitu → `UNRELIABLE` (prędkość 0).
 *    Przerwa w danych / nasycenie czujnika / nieznany zakres → `INTERRUPTED` (prędkość 0).
 *    **Z obu stanów moduł wraca sam** przy najbliższym bezruchu (bez ponownej kalibracji od zera).
 *
 * **Sterowanie z zewnątrz.** [zeroVelocityUpdate] zeruje prędkość na żądanie, np. gdy inny moduł (detektor faz)
 * uznał pauzę; działa też w stanach `UNRELIABLE` / `INTERRUPTED` i od razu z nich wyprowadza. [calibrate]
 * zaczyna kalibrację od nowa (`INITIALIZING`). Własne wykrywanie bezruchu z punktu 3 działa niezależnie od tego.
 *
 * **Czas** to zegar modułu ([ImuData.controllerTimestampUs], 32-bit `micros()` z obsługą przepełnienia).
 * Próbki są porządkowane po nim, nie po czasie odbioru – kilka pomiarów w jednym pakiecie BLE (planowane
 * paczkowanie) ma ten sam czas odbioru, ale różne czasy modułu. Restart modułu (zegar od zera) jest rozpoznawany
 * po czasie odbioru i traktowany jak przerwa.
 *
 * Ograniczenia: prędkość pozioma i położenie dryfują (brak odniesienia); powtórzenia bez żadnego zatrzymania
 * (touch-and-go) nie dają ZUPT, więc błąd rośnie do najbliższej pauzy. Wartości domyślne dobrane na symulatorze.
 */
class VelocityMotionModule(
    private val settings: VelocityTrackerSettings = VelocityTrackerSettings(),
) : IMotionModule {

    private val estimators = HashMap<String, DeviceVelocityEstimator>()
    private var state = MotionState()

    override fun update(data: List<ImuData>): MotionState {
        val updates = LinkedHashMap<String, DeviceMotionState>()
        for ((deviceId, samples) in data.groupBy { it.deviceId }) {
            val estimator = estimators.getOrPut(deviceId) { DeviceVelocityEstimator(deviceId, settings) }
            var changed = false
            for (sample in estimator.inControllerOrder(samples)) {
                if (estimator.process(sample)) changed = true
            }
            if (changed) updates[deviceId] = estimator.snapshot()
        }
        state = MotionState(devices = state.devices + updates, updatedDeviceIds = updates.keys.toSet())
        return state
    }

    override fun getState(): MotionState = state

    /** Zerowanie prędkości we wszystkich modułach, które mają już kalibrację (patrz [DeviceVelocityEstimator.forceZeroVelocity]). */
    override fun zeroVelocityUpdate() {
        estimators.values.forEach { it.forceZeroVelocity() }
        publishAll()
    }

    /** Kalibracja od nowa we wszystkich modułach: wymaga ponownie bezruchu przez czas kalibracji. */
    override fun calibrate() {
        estimators.values.forEach { it.recalibrate() }
        publishAll()
    }

    private fun publishAll() {
        val snapshots = estimators.mapValues { it.value.snapshot() }
        state = MotionState(devices = state.devices + snapshots, updatedDeviceIds = snapshots.keys)
    }

    override fun reset(): MotionState {
        estimators.clear()
        state = MotionState()
        return state
    }
}

/** Estymator jednego modułu – patrz [VelocityMotionModule]. */
internal class DeviceVelocityEstimator(
    private val deviceId: String,
    private val settings: VelocityTrackerSettings,
) {
    var status = MotionStatus.INITIALIZING
        private set
    var velocity = MotionVector3()
        private set
    var linearAcceleration = MotionVector3()
        private set

    private var lastControllerUs: Long? = null
    private var lastReceptionUs = 0L

    // Kalibracja.
    private var calibrationAccelerationSum = MotionVector3()
    private var calibrationAngularVelocitySum = MotionVector3()
    private var calibrationSamples = 0
    private var calibrationSeconds = 0.0
    private var calibrationAnchor: MotionVector3? = null

    // Śledzenie.
    /** Ostatnie przyspieszenie w osiach czujnika (m/s²) – do korekty przechyłu przy zerowaniu z zewnątrz. */
    private var lastAcceleration: MotionVector3? = null
    private var orientation = Quaternion.IDENTITY
    private var gravityReference = MotionVector3(0.0, 0.0, GRAVITY)
    private var gyroscopeBias = MotionVector3()
    private var previousAngularVelocity = MotionVector3()
    private var previousLinear = MotionVector3()
    private var stillSeconds = 0.0
    private var velocityUncertainty = 0.0
    private var orientationUncertaintyRadians = 0.0
    /** Po przerwie / niepewności orientacja mogła się rozjechać – w pierwszym bezruchu korygujemy przechył w całości. */
    private var fullTiltCorrectionPending = false

    fun snapshot(): DeviceMotionState = DeviceMotionState(
        deviceId = deviceId,
        velX = velocity.x,
        velY = velocity.y,
        velZ = velocity.z,
        accX = linearAcceleration.x,
        accY = linearAcceleration.y,
        accZ = linearAcceleration.z,
        estimationStatus = status,
    )

    /** Porządkuje paczkę próbek po czasie modułu (z przepełnieniem) względem ostatniej przetworzonej. */
    fun inControllerOrder(samples: List<ImuData>): List<ImuData> {
        if (samples.size < 2) return samples
        val reference = lastControllerUs ?: samples.first().controllerTimestampUs
        return samples.sortedBy { signedDeltaUs(it.controllerTimestampUs, reference) }
    }

    /** Przetwarza próbkę; `true`, gdy zmienił się stan do pokazania. */
    fun process(sample: ImuData): Boolean {
        val elapsedSeconds = elapsedSeconds(sample) ?: return false
        if (elapsedSeconds.isNaN()) {
            // Przerwa w danych albo restart modułu.
            interrupt()
            return true
        }

        val accelLsbPerG = accelerationLsbPerG(sample.accelRangeRaw)
        val gyroLsbPerDps = angularVelocityLsbPerDps(sample.gyroRangeRaw)
        if (accelLsbPerG == null || gyroLsbPerDps == null || sample.isSaturated()) {
            interrupt()
            return true
        }
        val acceleration = MotionVector3(sample.accelX.toDouble(), sample.accelY.toDouble(), sample.accelZ.toDouble()) * (GRAVITY / accelLsbPerG)
        val angularVelocity = MotionVector3(sample.gyroX.toDouble(), sample.gyroY.toDouble(), sample.gyroZ.toDouble()) * (1.0 / gyroLsbPerDps)

        lastAcceleration = acceleration
        if (status == MotionStatus.INITIALIZING) {
            calibrate(acceleration, angularVelocity, elapsedSeconds)
        } else {
            track(acceleration, angularVelocity, elapsedSeconds)
        }
        return true
    }

    /**
     * Czas od poprzedniej próbki (s). `null` = próbka do pominięcia (duplikat, spóźniona);
     * `NaN` = przerwa dłuższa niż dopuszczalna albo restart zegara modułu.
     */
    private fun elapsedSeconds(sample: ImuData): Double? {
        val last = lastControllerUs
        if (last == null) {
            accept(sample)
            return 0.0
        }
        val deltaUs = signedDeltaUs(sample.controllerTimestampUs, last)
        if (deltaUs <= 0) {
            // Zegar modułu „cofnął się”, a czas odbioru poszedł wyraźnie do przodu → moduł się zrestartował.
            val receptionGapUs = sample.receptionTimestampUs - lastReceptionUs
            if (deltaUs < 0 && receptionGapUs > settings.maxSampleGapSeconds * 1_000_000) {
                accept(sample)
                return Double.NaN
            }
            return null
        }
        accept(sample)
        val seconds = deltaUs / 1_000_000.0
        return if (seconds > settings.maxSampleGapSeconds) Double.NaN else seconds
    }

    private fun accept(sample: ImuData) {
        lastControllerUs = sample.controllerTimestampUs
        lastReceptionUs = sample.receptionTimestampUs
    }

    private fun calibrate(acceleration: MotionVector3, angularVelocity: MotionVector3, elapsedSeconds: Double) {
        val still = abs(acceleration.magnitude - GRAVITY) <= settings.stillAccelerationToleranceMs2 &&
            angularVelocity.magnitude <= settings.stillAngularVelocityToleranceDps
        val anchor = calibrationAnchor
        if (!still || (anchor != null && (acceleration - anchor).magnitude > settings.stillAccelerationToleranceMs2)) {
            resetCalibration()
            return
        }
        if (anchor == null) calibrationAnchor = acceleration else calibrationSeconds += elapsedSeconds
        calibrationAccelerationSum = calibrationAccelerationSum + acceleration
        calibrationAngularVelocitySum = calibrationAngularVelocitySum + angularVelocity
        calibrationSamples++
        if (calibrationSamples < 2 || calibrationSeconds + 1e-9 < settings.calibrationDurationSeconds) return

        val gravityInSensor = calibrationAccelerationSum * (1.0 / calibrationSamples)
        gyroscopeBias = calibrationAngularVelocitySum * (1.0 / calibrationSamples)
        gravityReference = MotionVector3(0.0, 0.0, gravityInSensor.magnitude)
        // Orientacja: obraca wektor grawitacji zmierzony w osiach czujnika na oś +Z układu odniesienia.
        orientation = Quaternion.align(gravityInSensor, gravityReference, 1.0)
        previousAngularVelocity = MotionVector3()
        zeroVelocityUpdate()
    }

    private fun track(acceleration: MotionVector3, angularVelocity: MotionVector3, elapsedSeconds: Double) {
        if (elapsedSeconds <= 0.0) return
        val corrected = angularVelocity - gyroscopeBias
        // Orientacja: całka prędkości kątowej (trapezy).
        orientation = (orientation * Quaternion.fromRotationVector((previousAngularVelocity + corrected) * (0.5 * elapsedSeconds * PI / 180.0))).normalized()
        previousAngularVelocity = corrected

        val reference = orientation.rotate(acceleration)
        val linear = reference - gravityReference

        val stillCandidate = abs(acceleration.magnitude - gravityReference.magnitude) <= settings.stillAccelerationToleranceMs2 &&
            corrected.magnitude <= settings.stillAngularVelocityToleranceDps
        stillSeconds = if (stillCandidate) stillSeconds + elapsedSeconds else 0.0

        if (stillCandidate && stillSeconds >= settings.stillDurationSeconds && zuptAllowed()) {
            // Korekta przechyłu (grawitacja wskazuje pion) i powolne doganianie dryfu żyroskopu.
            val weight = if (fullTiltCorrectionPending) 1.0 else 1.0 - exp(-elapsedSeconds / settings.tiltCorrectionTimeConstantSeconds)
            orientation = (Quaternion.align(reference, gravityReference, weight) * orientation).normalized()
            val biasWeight = 1.0 - exp(-elapsedSeconds / GYRO_BIAS_TIME_CONSTANT_SECONDS)
            gyroscopeBias = gyroscopeBias * (1.0 - biasWeight) + angularVelocity * biasWeight
            fullTiltCorrectionPending = false
            zeroVelocityUpdate()
            return
        }

        if (status == MotionStatus.INTERRUPTED || status == MotionStatus.UNRELIABLE) {
            // Prędkość nieznana do najbliższego bezruchu.
            linearAcceleration = linear
            return
        }

        status = MotionStatus.TRACKING
        val denoised = MotionVector3(linear.x.withoutNoise(), linear.y.withoutNoise(), linear.z.withoutNoise())
        linearAcceleration = denoised

        // Niepewność: błąd przyspieszenia + grawitacja „wyciekająca” przez błąd przechyłu.
        orientationUncertaintyRadians += Math.toRadians(settings.angularVelocityErrorDps) * elapsedSeconds
        velocityUncertainty += (settings.accelerationErrorMs2 + GRAVITY * orientationUncertaintyRadians) * elapsedSeconds
        if (velocityUncertainty > settings.maxVelocityUncertaintyMs) {
            status = MotionStatus.UNRELIABLE
            velocity = MotionVector3()
            previousLinear = MotionVector3()
            fullTiltCorrectionPending = true
            return
        }

        velocity = velocity + (previousLinear + denoised) * (0.5 * elapsedSeconds)
        previousLinear = denoised
    }

    /**
     * Czy bezruch może wyzerować prędkość: w stanach „prędkość nieznana” i w trwającym bezruchu zawsze;
     * w ruchu – gdy prędkość już jest mała albo bezruch trwa długo (patrz [VelocityTrackerSettings.zeroVelocityGateMs]).
     */
    private fun zuptAllowed(): Boolean = when (status) {
        MotionStatus.STATIONARY, MotionStatus.INTERRUPTED, MotionStatus.UNRELIABLE -> true
        else -> velocity.magnitude <= settings.zeroVelocityGateMs || stillSeconds >= settings.longStillDurationSeconds
    }

    /**
     * Zerowanie na żądanie (moduł stoi – tak twierdzi np. detektor faz). Bez kalibracji nic nie robi.
     * Przechył korygujemy do ostatniego odczytu grawitacji: w całości po przerwie / niepewności, inaczej częściowo,
     * bo pojedynczy odczyt w pauzie z drżeniem rąk jest zaszumiony. Dryfu żyroskopu nie ruszamy – do tego potrzebny
     * jest dłuższy, pewny bezruch (wykrywany w [track]).
     */
    fun forceZeroVelocity() {
        if (status == MotionStatus.INITIALIZING) return
        lastAcceleration?.let { acceleration ->
            val weight = if (fullTiltCorrectionPending) 1.0 else EXTERNAL_TILT_CORRECTION_WEIGHT
            orientation = (Quaternion.align(orientation.rotate(acceleration), gravityReference, weight) * orientation).normalized()
        }
        fullTiltCorrectionPending = false
        stillSeconds = 0.0
        zeroVelocityUpdate()
    }

    /** Kalibracja od nowa – stan jak po połączeniu modułu (czas ostatniej próbki zostaje). */
    fun recalibrate() {
        status = MotionStatus.INITIALIZING
        resetCalibration()
        orientation = Quaternion.IDENTITY
        gyroscopeBias = MotionVector3()
        previousAngularVelocity = MotionVector3()
        stillSeconds = 0.0
        fullTiltCorrectionPending = false
        velocity = MotionVector3()
        linearAcceleration = MotionVector3()
        previousLinear = MotionVector3()
        velocityUncertainty = 0.0
        orientationUncertaintyRadians = 0.0
    }

    private fun zeroVelocityUpdate() {
        status = MotionStatus.STATIONARY
        velocity = MotionVector3()
        linearAcceleration = MotionVector3()
        previousLinear = MotionVector3()
        velocityUncertainty = 0.0
        orientationUncertaintyRadians = 0.0
    }

    private fun interrupt() {
        stillSeconds = 0.0
        if (status == MotionStatus.INITIALIZING) {
            resetCalibration()
            return
        }
        status = MotionStatus.INTERRUPTED
        velocity = MotionVector3()
        linearAcceleration = MotionVector3()
        previousLinear = MotionVector3()
        previousAngularVelocity = MotionVector3()
        fullTiltCorrectionPending = true
    }

    private fun resetCalibration() {
        calibrationAnchor = null
        calibrationAccelerationSum = MotionVector3()
        calibrationAngularVelocitySum = MotionVector3()
        calibrationSamples = 0
        calibrationSeconds = 0.0
    }

    private fun Double.withoutNoise(): Double = if (abs(this) <= settings.accelerationDeadbandMs2) 0.0 else this

    private companion object {
        const val GRAVITY = 9.80665
        /** Dryf żyroskopu doganiamy wolniej niż przechył – krótkie pauzy z drżeniem rąk nie mogą go przestawić. */
        const val GYRO_BIAS_TIME_CONSTANT_SECONDS = 2.0
        /** Jaką część odchyłki przechyłu poprawia jedno zerowanie z zewnątrz (gdy nie było przerwy). */
        const val EXTERNAL_TILT_CORRECTION_WEIGHT = 0.3
    }
}

/** LSB/g dla kodu zakresu akcelerometru BMI270 (0..3 = ±2/4/8/16 g); `null` = nieznany. */
internal fun accelerationLsbPerG(rangeRaw: Int): Double? = when (rangeRaw) {
    0 -> 16_384.0
    1 -> 8_192.0
    2 -> 4_096.0
    3 -> 2_048.0
    else -> null
}

/** LSB/(°/s) dla kodu zakresu żyroskopu BMI270 (0..4 = ±2000/1000/500/250/125 °/s); `null` = nieznany. */
internal fun angularVelocityLsbPerDps(rangeRaw: Int): Double? = when (rangeRaw) {
    0 -> 16.384
    1 -> 32.768
    2 -> 65.536
    3 -> 131.072
    4 -> 262.144
    else -> null
}

/**
 * Różnica czasów modułu `current − previous` w µs. Dla 32-bitowego `micros()` (0..2³²−1) z obsługą przepełnienia:
 * wynik w zakresie [−2³¹, 2³¹), więc próbka „sprzed” daje wartość ujemną zamiast ogromnej dodatniej.
 */
internal fun signedDeltaUs(current: Long, previous: Long): Long {
    val both32Bit = current in 0..UINT32_MAX && previous in 0..UINT32_MAX
    if (!both32Bit) return current - previous
    val forward = (current - previous) and UINT32_MAX
    return if (forward >= HALF_RANGE) forward - (UINT32_MAX + 1) else forward
}

private const val UINT32_MAX = 0xFFFF_FFFFL
private const val HALF_RANGE = 0x8000_0000L

private fun ImuData.isSaturated(): Boolean =
    listOf(accelX, accelY, accelZ, gyroX, gyroY, gyroZ).any { it == Short.MIN_VALUE || it == Short.MAX_VALUE }

/** Kwaternion jednostkowy: obrót z osi czujnika do układu odniesienia. */
private data class Quaternion(val w: Double, val x: Double, val y: Double, val z: Double) {
    operator fun times(other: Quaternion) = Quaternion(
        w * other.w - x * other.x - y * other.y - z * other.z,
        w * other.x + x * other.w + y * other.z - z * other.y,
        w * other.y - x * other.z + y * other.w + z * other.x,
        w * other.z + x * other.y - y * other.x + z * other.w,
    )

    fun normalized(): Quaternion {
        val norm = sqrt(w * w + x * x + y * y + z * z)
        return Quaternion(w / norm, x / norm, y / norm, z / norm)
    }

    /** Obraca wektor: v' = q·v·q⁻¹ (postać bez mnożenia kwaternionów). */
    fun rotate(vector: MotionVector3): MotionVector3 {
        val imaginary = MotionVector3(x, y, z)
        val twiceCross = imaginary.cross(vector) * 2.0
        return vector + twiceCross * w + imaginary.cross(twiceCross)
    }

    companion object {
        val IDENTITY = Quaternion(1.0, 0.0, 0.0, 0.0)

        /** Obrót o wektor [vector] (oś × kąt w radianach). */
        fun fromRotationVector(vector: MotionVector3): Quaternion {
            val angle = vector.magnitude
            if (angle < 1e-12) return IDENTITY
            val scale = sin(angle / 2.0) / angle
            return Quaternion(cos(angle / 2.0), vector.x * scale, vector.y * scale, vector.z * scale)
        }

        /** Obrót przenoszący kierunek [from] na [to], wykonany w ułamku [weight] (0..1). */
        fun align(from: MotionVector3, to: MotionVector3, weight: Double): Quaternion {
            val cross = from.cross(to)
            val crossMagnitude = cross.magnitude
            val dot = from.x * to.x + from.y * to.y + from.z * to.z
            if (crossMagnitude < 1e-12) {
                if (dot >= 0.0) return IDENTITY
                // Wektory przeciwne: obrót o π wokół dowolnej osi prostopadłej.
                val perpendicular = from.cross(if (abs(from.x) < abs(from.z)) MotionVector3(1.0, 0.0, 0.0) else MotionVector3(0.0, 0.0, 1.0))
                return fromRotationVector(perpendicular * (PI * weight / perpendicular.magnitude))
            }
            return fromRotationVector(cross * (atan2(crossMagnitude, dot) * weight / crossMagnitude))
        }
    }
}
