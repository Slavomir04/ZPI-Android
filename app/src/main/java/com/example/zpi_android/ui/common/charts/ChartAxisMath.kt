package com.example.zpi_android.ui.common.charts

import java.text.DecimalFormatSymbols
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/*
 * Czysta matematyka osi wykresów – bez Compose i bez Vico, żeby dało się ją sprawdzić zwykłym testem JUnit.
 */

/** Kolejne „okrągłe” mnożniki odstępu etykiet: 1, 2, 5, 10, 20, 50, 100… */
private val ROUND_MULTIPLIERS = doubleArrayOf(1.0, 2.0, 5.0, 10.0)

/**
 * Najmniejszy okrągły odstęp etykiet (1·10ⁿ, 2·10ⁿ albo 5·10ⁿ), który jest nie mniejszy niż [minimum].
 * Przykład: 0,7 → 1; 3 → 5; 16 → 20; 120 → 200.
 */
internal fun roundLabelInterval(minimum: Double): Double {
    if (minimum.isNaN() || minimum <= 0.0 || minimum.isInfinite()) return 1.0
    val magnitude = 10.0.pow(floor(log10(minimum)))
    for (multiplier in ROUND_MULTIPLIERS) {
        val candidate = multiplier * magnitude
        if (candidate >= minimum * (1 - EPSILON)) return candidate
    }
    return 10 * magnitude
}

/**
 * Wielokrotności [interval] z przedziału [from]..[to] (włącznie), np. (0, 47, 10) → 0, 10, 20, 30, 40.
 * Liczba etykiet jest ograniczona, żeby błędne dane nie zamroziły rysowania.
 */
internal fun labelValuesBetween(from: Double, to: Double, interval: Double): List<Double> {
    if (interval <= 0.0 || interval.isNaN() || from.isNaN() || to.isNaN() || to < from) return emptyList()
    val first = ceil(from / interval - EPSILON).toLong()
    val last = floor(to / interval + EPSILON).toLong()
    if (last < first) return emptyList()
    val count = (last - first + 1).coerceAtMost(MAX_LABELS.toLong()).toInt()
    // Mnożenie zamiast sumowania – bez kumulacji błędów (0,1 + 0,1 + … ≠ 0,3).
    return List(count) { index -> (first + index) * interval }
}

/**
 * Separator dziesiętny z ustawień języka telefonu – ten sam, którego używa `"%.1f".format(...)` w kafelkach,
 * więc wykres i statystyki pokazują liczby tak samo („4,8” po polsku, „4.8” po angielsku).
 */
internal fun deviceDecimalSeparator(): String = DecimalFormatSymbols.getInstance().decimalSeparator.toString()

private const val EPSILON = 1e-9
private const val MAX_LABELS = 500
