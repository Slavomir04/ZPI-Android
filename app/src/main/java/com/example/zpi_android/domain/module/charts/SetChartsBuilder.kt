package com.example.zpi_android.domain.module.charts

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.ChartValues
import com.example.zpi_android.domain.exercise.SetCharts
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.module.modules.motion.velocity.TimedVelocity
import com.example.zpi_android.domain.module.movement.MotionSignal
import com.example.zpi_android.domain.module.movement.byDeviceInTimeOrder
import java.util.TreeMap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Wykresy serii z jej surowych próbek – liczone raz, po zakończeniu serii.
 *
 * 1. Gęsty przebieg na siatce [BIN_MS] (prędkość: średnia w przedziale, przyspieszenie: maksimum w przedziale –
 *    szczyty nie giną). Przedziały bez próbek są pomijane, a nie wypełniane zerem.
 * 2. Przycięcie do startu zegara serii: kalibracja (bezruch przed serią) nie trafia na wykres.
 * 3. Uproszczenie [ChartSimplifier] z błędem [VELOCITY_EPSILON_MS] / [ACCELERATION_EPSILON_MS2]
 *    i limitem [MAX_POINTS] punktów na wykres.
 */
object SetChartsBuilder {

    /** Szerokość przedziału gęstego przebiegu (ms) – szersza niż odstęp próbek przy 66 Hz (15 ms). */
    const val BIN_MS = 20

    /** Dopuszczalny błąd wykresu prędkości (m/s). */
    const val VELOCITY_EPSILON_MS = 0.02f

    /** Dopuszczalny błąd wykresu przyspieszenia (m/s²). */
    const val ACCELERATION_EPSILON_MS2 = 0.15f

    /** Najwięcej punktów na jeden wykres serii. */
    const val MAX_POINTS = 600

    /**
     * @param samples surowe próbki serii (od początku kalibracji)
     * @param velocity prędkość z [com.example.zpi_android.domain.module.modules.motion.velocity.VelocityAnalysis.track]
     *   albo `null`, gdy prędkość nie była mierzona
     * @param sides przypisanie stron (symetria) – wtedy przyspieszenie lewe i prawe osobno
     * @param calibrationOffsetMs ile ms od początku [samples] trwała kalibracja – tyle ucinamy
     * @param includeAcceleration czy liczyć wykres przyspieszenia
     */
    fun build(
        setNumber: Int,
        samples: List<ImuData>,
        velocity: Map<String, List<TimedVelocity>>?,
        sides: SideAssignment?,
        calibrationOffsetMs: Long,
        includeAcceleration: Boolean,
    ): SetCharts = SetCharts(
        setNumber = setNumber,
        velocity = velocity?.let { velocityChart(it, calibrationOffsetMs) },
        acceleration = if (includeAcceleration) accelerationChart(samples, sides, calibrationOffsetMs) else null,
    )

    /** Prędkość pionowa: średnia modułów w przedziale; fragment niewiarygodny = 0 (jak na podglądzie). */
    internal fun velocityChart(series: Map<String, List<TimedVelocity>>, startMs: Long): ChartData? {
        val perDevice = series.values.map { points ->
            points.groupBy { it.offsetMs / BIN_MS }.mapValues { (_, bin) -> bin.map { if (it.reliable) it.verticalMs else 0.0 }.average() }
        }
        val bins = TreeMap<Long, Double>()
        perDevice.flatMap { it.keys }.toSet().forEach { bin ->
            bins[bin] = perDevice.mapNotNull { it[bin] }.average()
        }
        return simplified(bins.mapValues { listOf(it.value.toFloat()) }, startMs, listOf(ChartKeys.VELOCITY), listOf(VELOCITY_EPSILON_MS), decimals = 3)
    }

    /** Przyspieszenie ruchu |‖a‖ − g| (wygładzone): maksimum w przedziale; z symetrią – lewe i prawe. */
    internal fun accelerationChart(samples: List<ImuData>, sides: SideAssignment?, startMs: Long): ChartData? {
        val perDevice = samples.byDeviceInTimeOrder().mapValues { (_, deviceSamples) -> accelerationBins(deviceSamples) }
        if (perDevice.isEmpty()) return null
        return if (sides != null) {
            val left = perDevice[sides.leftDeviceId].orEmpty()
            val right = perDevice[sides.rightDeviceId].orEmpty()
            val bins = TreeMap<Long, List<Float>>()
            (left.keys + right.keys).forEach { bin -> bins[bin] = listOf(left[bin] ?: 0f, right[bin] ?: 0f) }
            simplified(bins, startMs, listOf(ChartKeys.LEFT, ChartKeys.RIGHT), listOf(ACCELERATION_EPSILON_MS2, ACCELERATION_EPSILON_MS2), decimals = 2)
        } else {
            val bins = TreeMap<Long, List<Float>>()
            perDevice.values.flatMap { it.keys }.toSet().forEach { bin ->
                bins[bin] = listOf(perDevice.values.mapNotNull { it[bin] }.max())
            }
            simplified(bins, startMs, listOf(ChartKeys.COMBINED), listOf(ACCELERATION_EPSILON_MS2), decimals = 2)
        }
    }

    /** Maksimum sygnału ruchu w przedziałach [BIN_MS], czas od pierwszej próbki modułu. */
    private fun accelerationBins(deviceSamples: List<ImuData>): Map<Long, Float> {
        val signal = MotionSignal()
        val bins = HashMap<Long, Float>()
        var originUs: Long? = null
        for (sample in deviceSamples) {
            val timeUs = signal.addIfNewer(sample) ?: continue
            val origin = originUs ?: timeUs.also { originUs = it }
            val bin = (timeUs - origin) / 1_000 / BIN_MS
            bins[bin] = max(bins[bin] ?: 0f, signal.value)
        }
        return bins
    }

    /**
     * Przedziały (numer → wartości serii) → punkty od startu serii, uproszczone i zaokrąglone.
     * `null`, gdy po przycięciu zostają mniej niż 2 punkty.
     */
    private fun simplified(
        bins: Map<Long, List<Float>>,
        startMs: Long,
        keys: List<String>,
        epsilons: List<Float>,
        decimals: Int,
    ): ChartData? {
        val entries = bins.entries
            .map { (bin, values) -> bin * BIN_MS - startMs to values }
            .filter { (timeMs, _) -> timeMs >= 0 }
            .sortedBy { it.first }
        if (entries.size < 2) return null
        val times = LongArray(entries.size) { entries[it].first }
        val series = keys.indices.map { s -> FloatArray(entries.size) { entries[it].second[s] } }
        val kept = ChartSimplifier.simplify(times, series, epsilons, MAX_POINTS)
        return ChartData(
            timesMs = kept.map { times[it].toInt() },
            series = keys.mapIndexed { s, key -> ChartValues(key, kept.map { series[s][it].rounded(decimals) }) },
        )
    }

    private fun Float.rounded(decimals: Int): Float {
        val scale = when (decimals) {
            2 -> 100f
            3 -> 1_000f
            else -> 1f
        }
        return (this * scale).roundToInt() / scale
    }
}
