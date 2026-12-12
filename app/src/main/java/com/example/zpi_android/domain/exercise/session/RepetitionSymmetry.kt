package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.exercise.BodySide
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Experimental symmetry of one pull from the tilt of the barbell, measured by one module: the largest angle between
 * the barbell and its position on the floor before the pull, from the start of the pull until the lowering starts.
 * An end that rises ahead of the other tilts the barbell, also when both ends reach the top together.
 */
data class RepetitionSymmetry(
    /** Largest tilt in degrees, never negative. */
    val tiltDegrees: Double,
    /** End of the barbell that was higher then; null when the barbell stayed level. */
    val higherSide: BodySide?,
) {
    /** How much higher that end was, for loaded ends [LOADED_ENDS_DISTANCE_M] apart. */
    val heightDifferenceCm: Double get() = LOADED_ENDS_DISTANCE_M * 100 * sin(Math.toRadians(tiltDegrees))

    val rating: TiltRating
        get() = when {
            tiltDegrees <= LEVEL_MAX_DEGREES -> TiltRating.LEVEL
            tiltDegrees <= SLIGHT_MAX_DEGREES -> TiltRating.SLIGHT
            else -> TiltRating.UNEVEN
        }

    /** 100 for a level barbell, [PERCENT_PER_DEGREE] less for every degree of tilt. */
    val percent: Int get() = (100 - PERCENT_PER_DEGREE * tiltDegrees).roundToInt().coerceIn(0, 100)

    companion object {
        const val ALGORITHM_VERSION = "bar-tilt-v2"

        /** Between the middles of the plates of an olympic barbell. */
        const val LOADED_ENDS_DISTANCE_M = 1.3

        /** Straight pulls of a test bar tilted it by 1–2.4° in recordings, deliberately uneven ones by 14–29°. */
        const val LEVEL_MAX_DEGREES = 2.5
        const val SLIGHT_MAX_DEGREES = 5.0
        const val PERCENT_PER_DEGREE = 4.0

        /**
         * Tilt rounded to 0.1°, as it is shown and rated.
         * @param deviation tilt against the floor, positive when the right end is higher
         */
        internal fun of(deviation: Double): RepetitionSymmetry {
            val degrees = (abs(deviation) * 10).roundToInt() / 10.0
            return RepetitionSymmetry(
                tiltDegrees = degrees,
                higherSide = when {
                    degrees == 0.0 -> null
                    deviation > 0.0 -> BodySide.RIGHT
                    else -> BodySide.LEFT
                },
            )
        }
    }
}

enum class TiltRating { LEVEL, SLIGHT, UNEVEN }
