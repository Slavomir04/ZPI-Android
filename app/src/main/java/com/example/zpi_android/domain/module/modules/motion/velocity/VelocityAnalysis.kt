package com.example.zpi_android.domain.module.modules.motion.velocity

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.modules.motion.MotionStatus
import com.example.zpi_android.domain.module.movement.RestInterval

/**
 * Prędkość pionowa jednego modułu w chwili [offsetMs].
 *
 * @property offsetMs czas od pierwszej próbki modułu w serii (ms, zegar modułu) – ta sama podstawa co
 *   początki/końce powtórzeń z licznika powtórzeń
 * @property verticalMs prędkość pionowa (m/s, w górę dodatnia)
 * @property reliable czy estymata jest wiarygodna (status TRACKING albo STATIONARY)
 */
data class TimedVelocity(val offsetMs: Long, val verticalMs: Double, val reliable: Boolean)

/**
 * Prędkość jednego powtórzenia.
 *
 * @property peakMs szczytowa prędkość w górę (m/s)
 * @property meanConcentricMs średnia prędkość fazy w górę (m/s) – podstawowa metryka treningu opartego na prędkości;
 *   `null`, gdy w powtórzeniu nie było ruchu w górę
 */
data class RepVelocity(val peakMs: Double, val meanConcentricMs: Double?)

/**
 * Prędkość serii liczona po jej zakończeniu z surowych próbek – tym samym algorytmem co na żywo ([VelocityMotionModule]),
 * ale bez filtra wygładzającego z ModuleService (dokładniej) i z czasem z zegara modułu, zgodnym z czasami powtórzeń.
 *
 * Fazę koncentryczną utożsamiamy z ruchem **w górę** – tak jest w martwym ciągu, przysiadzie, wyciskaniu.
 * Ćwiczenia z fazą koncentryczną w dół (np. ściąganie drążka) wymagałyby odwrócenia znaku.
 */
object VelocityAnalysis {
    /** Długość przedziału przebiegu do wykresu (ms). */
    const val DEFAULT_INTERVAL_MS = 100
    /** Prędkość w górę poniżej tej wartości nie liczy się do fazy koncentrycznej (szum, bezruch). */
    const val CONCENTRIC_MIN_MS = 0.05
    /**
     * Poszerzenie okna powtórzenia przy szukaniu szczytu (ms): granice z licznika powtórzeń i czas tej analizy
     * liczą się od nieco innych pierwszych próbek (rozgrzewka licznika), a próg startu ucina początek ruchu.
     */
    const val REP_WINDOW_MARGIN_MS = 300L
    /** Ile ms przed końcem odcinka bezruchu (początkiem ruchu) zerujemy prędkość – jeden krok silnika faz (10 Hz). */
    const val REST_END_ZUPT_LEAD_MS = 100L

    /**
     * Prędkość pionowa każdego modułu z próbek [samples] (w kolejności nagrania).
     *
     * @param restIntervals odcinki bezruchu według silnika faz (ms od pierwszej próbki w serii). Prędkość jest zerowana
     *   na początku każdego odcinka i tuż przed jego końcem ([REST_END_ZUPT_LEAD_MS] wcześniej – ostatnia chwila przed
     *   ruchem), tak jak na żywo zeruje ją ViewModel. Zerujemy punktowo, nie przez cały odcinek: ciągłe zerowanie
     *   blokowałoby własne wykrywanie bezruchu trackera (to ono koryguje dryf żyroskopu).
     */
    fun track(
        samples: List<ImuData>,
        settings: VelocityTrackerSettings = VelocityTrackerSettings(),
        restIntervals: List<RestInterval> = emptyList(),
    ): Map<String, List<TimedVelocity>> =
        samples.groupBy { it.deviceId }.mapValues { (deviceId, deviceSamples) ->
            val estimator = DeviceVelocityEstimator(deviceId, settings)
            val zuptPoints = restIntervals.flatMap { interval ->
                listOfNotNull(interval.startOffsetMs, (interval.endOffsetMs - REST_END_ZUPT_LEAD_MS).takeIf { it > interval.startOffsetMs })
            }.sorted()
            var nextZupt = 0
            val out = ArrayList<TimedVelocity>(deviceSamples.size)
            var previousUs: Long? = null
            var previousReceptionUs = 0L
            var elapsedUs = 0L
            for (sample in deviceSamples) {
                val last = previousUs
                if (last != null) {
                    val delta = signedDeltaUs(sample.controllerTimestampUs, last)
                    elapsedUs += when {
                        delta > 0 -> delta
                        // Restart modułu: zegar od zera – czas przybliżamy zegarem telefonu.
                        sample.receptionTimestampUs - previousReceptionUs > settings.maxSampleGapSeconds * 1_000_000 ->
                            sample.receptionTimestampUs - previousReceptionUs
                        else -> continue // duplikat albo próbka spóźniona
                    }
                }
                previousUs = sample.controllerTimestampUs
                previousReceptionUs = sample.receptionTimestampUs
                estimator.process(sample)
                var zupt = false
                while (nextZupt < zuptPoints.size && zuptPoints[nextZupt] <= elapsedUs / 1_000) {
                    nextZupt++
                    zupt = true
                }
                if (zupt) estimator.forceZeroVelocity()
                val reliable = estimator.status == MotionStatus.TRACKING || estimator.status == MotionStatus.STATIONARY
                out += TimedVelocity(elapsedUs / 1_000, estimator.velocity.z, reliable)
            }
            out
        }

    /**
     * Prędkość powtórzenia, które licznik powtórzeń wykrył między [startOffsetMs] a [endOffsetMs].
     *
     * Granice z licznika są tylko „adresem” powtórzenia: licznik zaczyna powtórzenie dopiero po przekroczeniu progu
     * przyspieszenia (z opóźnieniem wygładzania), więc ucina początek fazy w górę – a tam prędkość jest najmniejsza,
     * co zawyżałoby średnią (na symulatorze o ~8 %). Dlatego fazę w górę wyznaczamy z samej prędkości:
     * szczyt w oknie powtórzenia (poszerzonym o [REP_WINDOW_MARGIN_MS]) i od niego w obie strony, dopóki
     * prędkość w górę jest większa niż [CONCENTRIC_MIN_MS]. Dla każdego modułu osobno, potem średnia modułów
     * z wiarygodnymi danymi. `null`, gdy żaden ich nie miał.
     */
    fun repVelocity(series: Map<String, List<TimedVelocity>>, startOffsetMs: Long, endOffsetMs: Long): RepVelocity? {
        val searchStart = startOffsetMs - REP_WINDOW_MARGIN_MS
        val searchEnd = endOffsetMs + REP_WINDOW_MARGIN_MS
        val perDevice = series.values.mapNotNull { points ->
            val candidates = points.indices.filter { points[it].reliable && points[it].offsetMs in searchStart..searchEnd }
            if (candidates.isEmpty()) return@mapNotNull null
            val peakIndex = candidates.maxBy { points[it].verticalMs }
            val peak = points[peakIndex].verticalMs
            if (peak <= CONCENTRIC_MIN_MS) return@mapNotNull RepVelocity(peakMs = peak.coerceAtLeast(0.0), meanConcentricMs = null)
            fun isConcentric(index: Int) = points[index].reliable && points[index].verticalMs > CONCENTRIC_MIN_MS
            var first = peakIndex
            while (first > 0 && isConcentric(first - 1)) first--
            var last = peakIndex
            while (last < points.lastIndex && isConcentric(last + 1)) last++
            RepVelocity(peakMs = peak, meanConcentricMs = (first..last).map { points[it].verticalMs }.average())
        }
        if (perDevice.isEmpty()) return null
        val means = perDevice.mapNotNull { it.meanConcentricMs }
        return RepVelocity(
            peakMs = perDevice.map { it.peakMs }.average(),
            meanConcentricMs = means.takeIf { it.isNotEmpty() }?.average(),
        )
    }

    /** Szczytowa prędkość w górę w całej serii (średnia modułów); `null` bez wiarygodnych danych. */
    fun peak(series: Map<String, List<TimedVelocity>>): Double? =
        series.values.mapNotNull { points -> points.filter { it.reliable }.maxOfOrNull { it.verticalMs } }
            .takeIf { it.isNotEmpty() }?.average()?.coerceAtLeast(0.0)

    /**
     * Przebieg do wykresu: średnia prędkość pionowa w kolejnych przedziałach [intervalMs] (ze znakiem),
     * uśredniona po modułach. Przedział bez wiarygodnych danych = 0.
     */
    fun trace(series: Map<String, List<TimedVelocity>>, intervalMs: Int = DEFAULT_INTERVAL_MS): List<Float> {
        val perDevice = series.values.map { points ->
            val reliable = points.filter { it.reliable }
            if (reliable.isEmpty()) return@map emptyMap<Int, Double>()
            reliable.groupBy { (it.offsetMs / intervalMs).toInt() }.mapValues { (_, bucket) -> bucket.map { it.verticalMs }.average() }
        }
        val length = perDevice.maxOfOrNull { buckets -> (buckets.keys.maxOrNull() ?: -1) + 1 } ?: 0
        return List(length) { index ->
            val values = perDevice.mapNotNull { it[index] }
            if (values.isEmpty()) 0f else values.average().toFloat()
        }
    }
}
