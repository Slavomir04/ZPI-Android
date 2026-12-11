package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.exercise.BodySide
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepetitionSymmetryTest {

    @Test
    fun identicalPullsAreFullySymmetric() {
        val symmetry = RepetitionSymmetry.of(pull(), pull())!!

        assertEquals(100, symmetry.percent)
        assertNull(symmetry.dominantSide)
    }

    @Test
    fun proportionalPullsCompareLikeTheirMeanVelocities() {
        val symmetry = RepetitionSymmetry.of(pull(scale = 0.75), pull())!!

        assertEquals(75, symmetry.percent)
        assertEquals(BodySide.RIGHT, symmetry.dominantSide)
    }

    @Test
    fun anEndLaggingInTheMiddleOfThePullLowersSymmetryDespiteEqualMeans() {
        val lagging = pull(shapePower = 2.0)
        val symmetry = RepetitionSymmetry.of(pull(), lagging)!!

        assertEquals(pull().velocities.average(), lagging.velocities.average(), 0.15)
        assertTrue(symmetry.percent < 90)
    }

    @Test
    fun comparesModulesSampledAtDifferentTimes() {
        val symmetry = RepetitionSymmetry.of(pull(), pull(phaseMs = 7))!!

        assertTrue(symmetry.percent >= 98)
    }

    @Test
    fun needsUpwardMovementOfBothEnds() {
        assertNull(RepetitionSymmetry.of(pull(), pull(scale = -1.0)))
        assertNull(RepetitionSymmetry.of(pull(), TimedVelocities(listOf(0L, 16L), listOf(0.5, 0.5))))
    }

    /** Velocity of one end during an 800 ms pull; [shapePower] above 1 shifts its peak later. */
    private fun pull(scale: Double = 1.0, shapePower: Double = 1.0, phaseMs: Long = 0): TimedVelocities {
        val times = (phaseMs..800L step 16L).toList()
        return TimedVelocities(times, times.map { scale * 0.8 * sin(PI * Math.pow(it / 800.0, shapePower)) })
    }
}
