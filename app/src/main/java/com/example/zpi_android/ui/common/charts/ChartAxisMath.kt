package com.example.zpi_android.ui.common.charts

import java.text.DecimalFormatSymbols
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

private val ROUND_MULTIPLIERS = doubleArrayOf(1.0, 2.0, 5.0, 10.0)

internal fun roundLabelInterval(minimum: Double): Double {
    if (minimum.isNaN() || minimum <= 0.0 || minimum.isInfinite()) return 1.0
    val magnitude = 10.0.pow(floor(log10(minimum)))
    for (multiplier in ROUND_MULTIPLIERS) {
        val candidate = multiplier * magnitude
        if (candidate >= minimum * (1 - EPSILON)) return candidate
    }
    return 10 * magnitude
}

internal fun labelValuesBetween(from: Double, to: Double, interval: Double): List<Double> {
    if (interval <= 0.0 || interval.isNaN() || from.isNaN() || to.isNaN() || to < from) return emptyList()
    val first = ceil(from / interval - EPSILON).toLong()
    val last = floor(to / interval + EPSILON).toLong()
    if (last < first) return emptyList()
    val count = (last - first + 1).coerceAtMost(MAX_LABELS.toLong()).toInt()
    // Mnożenie zamiast sumowania – bez kumulacji błędów (0,1 + 0,1 + … ≠ 0,3).
    return List(count) { index -> (first + index) * interval }
}

internal fun deviceDecimalSeparator(): String = DecimalFormatSymbols.getInstance().decimalSeparator.toString()

private const val EPSILON = 1e-9
private const val MAX_LABELS = 500
