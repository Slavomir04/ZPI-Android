package com.example.zpi_android.domain.exercise

import kotlinx.serialization.Serializable

/**
 * Chart points of an exercise, stored in DATA instead of raw IMU samples.
 * Every field has a default, so new fields can be added without breaking older rows.
 */
@Serializable
data class ExerciseCharts(
    val formatVersion: Int = FORMAT_VERSION,
    val sets: List<SetCharts> = emptyList(),
) {
    fun forSet(setNumber: Int): SetCharts? = sets.firstOrNull { it.setNumber == setNumber }

    fun withSet(set: SetCharts): ExerciseCharts =
        copy(sets = (sets.filterNot { it.setNumber == set.setNumber } + set).sortedBy { it.setNumber })

    companion object {
        const val FORMAT_VERSION = 1
    }
}

/**
 * Charts of one set; time is counted from the start of the set.
 * @property velocity vertical velocity in m/s, upwards positive ([ChartKeys.VELOCITY])
 * @property acceleration movement acceleration without gravity in m/s² ([ChartKeys.COMBINED] or [ChartKeys.LEFT] and [ChartKeys.RIGHT])
 */
@Serializable
data class SetCharts(
    val setNumber: Int,
    val velocity: ChartData? = null,
    val acceleration: ChartData? = null,
)

/**
 * One chart: a shared time axis and one or more value series of the same length.
 * @property timesMs point times in ms from the start of the set, ascending
 */
@Serializable
data class ChartData(
    val timesMs: List<Int> = emptyList(),
    val series: List<ChartValues> = emptyList(),
    /** Time ranges in ms from the set start in which the values are only approximated. */
    val approximateRanges: List<ChartRange> = emptyList(),
    /** Time ranges with no measurement, drawn as 0. */
    val missingRanges: List<ChartRange> = emptyList(),
) {
    val isDrawable: Boolean
        get() = timesMs.size >= 2 && series.isNotEmpty() && series.all { it.values.size == timesMs.size }

    fun valuesOf(key: String): List<Float>? = series.firstOrNull { it.key == key }?.values
}

@Serializable
data class ChartRange(val startMs: Int, val endMs: Int)

@Serializable
data class ChartValues(
    val key: String,
    val values: List<Float> = emptyList(),
)

object ChartKeys {
    const val VELOCITY = "velocity"
    const val COMBINED = "combined"
    const val LEFT = "left"
    const val RIGHT = "right"
}
