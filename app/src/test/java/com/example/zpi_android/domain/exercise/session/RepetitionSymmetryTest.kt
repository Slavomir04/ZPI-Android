package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.exercise.BodySide
import org.junit.Assert.assertEquals
import org.junit.Test

class RepetitionSymmetryTest {

    @Test
    fun namesTheHigherEndOfTheBarbellWithTheTiltRoundedAsShown() {
        assertEquals(RepetitionSymmetry(2.0, BodySide.RIGHT), RepetitionSymmetry.of(2.04))
        assertEquals(RepetitionSymmetry(3.5, BodySide.LEFT), RepetitionSymmetry.of(-3.46))
        assertEquals(RepetitionSymmetry(0.0, null), RepetitionSymmetry.of(-0.04))
        assertEquals(TiltRating.LEVEL, RepetitionSymmetry.of(2.54).rating)
    }

    @Test
    fun givesTheHeightDifferenceOfTheLoadedEnds() {
        assertEquals(2.27, RepetitionSymmetry(1.0, BodySide.LEFT).heightDifferenceCm, 0.01)
        assertEquals(11.33, RepetitionSymmetry(5.0, BodySide.LEFT).heightDifferenceCm, 0.01)
        assertEquals(0.0, RepetitionSymmetry(0.0, null).heightDifferenceCm, 1e-9)
    }

    @Test
    fun ratesTheTiltByItsThresholds() {
        assertEquals(TiltRating.LEVEL, RepetitionSymmetry(2.5, BodySide.LEFT).rating)
        assertEquals(TiltRating.SLIGHT, RepetitionSymmetry(2.6, BodySide.LEFT).rating)
        assertEquals(TiltRating.SLIGHT, RepetitionSymmetry(5.0, BodySide.RIGHT).rating)
        assertEquals(TiltRating.UNEVEN, RepetitionSymmetry(5.1, BodySide.RIGHT).rating)
    }

    @Test
    fun lowersThePercentByFourPointsPerDegree() {
        assertEquals(100, RepetitionSymmetry(0.0, null).percent)
        assertEquals(90, RepetitionSymmetry(2.5, BodySide.LEFT).percent)
        assertEquals(80, RepetitionSymmetry(5.0, BodySide.LEFT).percent)
        assertEquals(0, RepetitionSymmetry(30.0, BodySide.RIGHT).percent)
    }
}
