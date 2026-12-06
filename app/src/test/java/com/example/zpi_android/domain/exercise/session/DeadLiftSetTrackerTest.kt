package com.example.zpi_android.domain.exercise.session

import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.domain.module.modules.phase.MovementPhase.OUTBOUND
import com.example.zpi_android.domain.module.modules.phase.MovementPhase.REST
import com.example.zpi_android.domain.module.modules.phase.MovementPhase.RETURN
import com.example.zpi_android.domain.module.modules.phase.RestPosition
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadLiftSetTrackerTest {

    @Test
    fun countsRepetitionsAndPausesOnlyOnTheFloor() {
        val lift = Lift(threeRepetitions())
        val result = lift.run()

        assertEquals(3, result.repetitions.size)
        assertEquals(listOf(1_000L, 4_000L, 7_000L), result.repetitions.map { it.startOffsetMs })
        assertEquals(listOf(3_200L, 6_200L, 9_200L), result.repetitions.map { it.endOffsetMs })
        assertEquals(listOf(BottomPause(3_200, 4_000), BottomPause(6_200, 7_000)), result.bottomPauses)
    }

    @Test
    fun measuresUpwardVelocityDespiteDriftOfTheMotionModule() {
        val result = Lift(threeRepetitions(), driftPerSecond = 0.1).run()

        for (repetition in result.repetitions) {
            assertEquals(2 / PI * PULL_VELOCITY, repetition.meanConcentricVelocityMetersPerSecond!!, 0.02)
            assertEquals(PULL_VELOCITY, repetition.peakConcentricVelocityMetersPerSecond!!, 0.02)
            assertEquals(PULL_VELOCITY * PI / 0.8, repetition.peakAccelerationMetersPerSecondSquared, 0.05)
        }
    }

    @Test
    fun velocityCurveIsZeroAtRestAndFollowsTheMovement() {
        val lift = Lift(threeRepetitions(), driftPerSecond = 0.1)
        val velocity = lift.run().velocity!!

        velocity.timesOffsetMs.zip(velocity.values).forEach { (offsetMs, value) ->
            assertEquals(lift.trueVelocity(lift.startedAtMs + offsetMs), value, 0.02)
        }
    }

    @Test
    fun recalibratesOnlyWhileTheBarbellIsStillDuringAStop() {
        val lift = Lift(threeRepetitions())
        lift.run()

        assertEquals(5, lift.calibrationTimes.size)
        for (timeMs in lift.calibrationTimes) {
            val stop = lift.segmentAt(timeMs)
            assertEquals(REST, stop.phase)
            assertTrue(timeMs - stop.startMs >= DeadLiftSetTracker.STILL_WINDOW_MS * 4 / 5)
        }
        lift.calibrationTimes.zipWithNext().forEach { (previous, next) ->
            assertTrue(next - previous >= DeadLiftSetTracker.RECALIBRATION_INTERVAL_MS)
        }
    }

    @Test
    fun measuresTheVelocityErrorAtStopsShorterThanThePhaseDelay() {
        val segments = shortStops()
        val lift = Lift(segments, driftPerSecond = 0.1)
        lift.run()

        val stops = segments.filter { it.phase == REST && it.durationMs < DeadLiftSetTracker.STILL_WINDOW_MS }
        assertTrue(lift.calibrationTimes.none { time -> stops.any { time in it.startMs until it.startMs + it.durationMs } })
        for (stop in stops) assertTrue(lift.zeroPoints.any { it.atMs in stop.startMs until stop.startMs + stop.durationMs })
        for (point in lift.zeroPoints) {
            assertEquals(REST, lift.segmentAt(point.atMs).phase)
            if (point.atMs !in lift.calibrationTimes) {
                assertEquals(0.1 * (point.atMs - lift.startedAtMs) / 1_000.0, point.velocity, 0.02)
            }
        }
    }

    @Test
    fun setsTheZeroPointToZeroAtEveryRestCalibration() {
        val lift = Lift(threeRepetitions(), driftPerSecond = 0.1)
        lift.run()

        assertEquals(lift.calibrationTimes.map { ZeroPoint(0.0, it) }, lift.calibrationZeroPoints)
    }

    @Test
    fun takesNoZeroPointWhileTheBarbellKeepsMoving() {
        val tracker = DeadLiftSetTracker(0)
        var timeMs = 0L
        fun moveFor(durationMs: Long) {
            val endMs = timeMs + durationMs
            while (timeMs < endMs) {
                timeMs += SAMPLE_PERIOD_MS
                tracker.onMotion(MotionSample(timeMs, 0.3, 0.0, 2.0 * sin(timeMs / 50.0), 0.0))
            }
        }
        tracker.onPhase(OUTBOUND, 0)
        moveFor(1_000)
        tracker.onPhase(REST, timeMs - LAG_MS)
        moveFor(500)

        assertNull(tracker.zeroPoint())
    }

    @Test
    fun forgetsTheZeroPointAfterABreakInData() {
        val tracker = DeadLiftSetTracker(0)
        var timeMs = 0L
        fun standFor(durationMs: Long, velocity: Double) {
            val endMs = timeMs + durationMs
            while (timeMs < endMs) {
                timeMs += SAMPLE_PERIOD_MS
                tracker.onMotion(MotionSample(timeMs, velocity, 0.0, 0.0, 0.0))
            }
        }
        standFor(300, velocity = 0.2)
        assertEquals(0.2, tracker.zeroPoint()!!.velocity, 1e-9)

        tracker.beginUnmeasured(timeMs)
        assertNull(tracker.zeroPoint())
        standFor(100, velocity = 0.5)
        assertNull(tracker.zeroPoint())
        standFor(200, velocity = 0.5)
        assertEquals(0.5, tracker.zeroPoint()!!.velocity, 1e-9)
    }

    @Test
    fun reportsStillnessOnlyDuringAConfirmedStop() {
        val lift = Lift(threeRepetitions())
        lift.run()

        for (timeMs in lift.stillTimes) assertEquals(REST, lift.segmentAt(timeMs).phase)
        assertTrue(lift.stillTimes.any { lift.segmentAt(it).startMs == lift.startedAtMs + 3_200 })
    }

    @Test
    fun countsThePullInProgressWhenTheSetEndsAtTheTop() {
        val result = Lift(listOf(Segment(REST, 1_000), Segment(OUTBOUND, 800), Segment(REST, 1_500))).run()

        assertEquals(1, result.repetitions.size)
        assertEquals(1_800L, result.repetitions.single().endOffsetMs)
        assertTrue(result.bottomPauses.isEmpty())
    }

    @Test
    fun measuresLoweringSpeedDespiteDriftOfTheMotionModule() {
        val result = Lift(threeRepetitions(), driftPerSecond = 0.1).run()

        for (repetition in result.repetitions) {
            assertEquals(2 / PI * LOWER_VELOCITY, repetition.meanEccentricVelocityMetersPerSecond!!, 0.02)
            assertEquals(LOWER_VELOCITY, repetition.peakEccentricVelocityMetersPerSecond!!, 0.02)
        }
    }

    @Test
    fun approximatesAMovementWithLargeDriftFromTheStillStopsAroundIt() {
        val lift = Lift(threeRepetitions(), driftBurst = 1_000L..1_800L)
        val result = lift.run()

        assertEquals(3, result.repetitions.size)
        val first = result.repetitions.first()
        assertEquals(2 / PI * PULL_VELOCITY, first.meanConcentricVelocityMetersPerSecond!!, 0.02)
        assertTrue(first.concentricApproximate)
        assertEquals(2 / PI * LOWER_VELOCITY, first.meanEccentricVelocityMetersPerSecond!!, 0.02)
        assertTrue(!first.eccentricApproximate)
        assertTrue(!result.repetitions.last().concentricApproximate)

        val velocity = result.velocity!!
        val approximate = velocity.approximateRangesMs.single()
        assertTrue(approximate.first >= 1_000 && approximate.last <= 1_800)
        assertTrue(velocity.missingRangesMs.isEmpty())
        assertTrue(result.toSetRecord(1, null, TrackingSettingsStep()).reps.first().concentricVelocityApproximate)
        assertEquals(1, result.toSetCharts(1).velocity!!.approximateRanges.size)
    }

    @Test
    fun anchorsAnApproximationAtTheEndWhereTheBarbellReallyStood() {
        val repetition = pullWithAFalseStopAtTheTop(driftPerSecond = 0.05).repetitions.single()

        assertTrue(repetition.concentricApproximate)
        assertEquals(FALSE_STOP_PEAK * (1 - cos(0.6 * PI)) / (0.6 * PI), repetition.meanConcentricVelocityMetersPerSecond!!, 0.03)
    }

    @Test
    fun leavesOutAnImplausibleApproximation() {
        val result = pullWithAFalseStopAtTheTop(driftPerSecond = 6.0)

        assertNull(result.repetitions.single().meanConcentricVelocityMetersPerSecond)
        val missing = result.velocity!!.missingRangesMs.single()
        assertTrue(missing.first >= 1_000 && missing.last <= 1_600 && missing.last - missing.first > 500)
    }

    @Test
    fun measuresASlowRepetitionWithoutAStopAtTheTop() {
        val slow = listOf(Segment(REST, 1_000), Segment(OUTBOUND, 2_500), Segment(RETURN, 2_500), Segment(REST, 1_500))
        val repetition = Lift(slow, driftPerSecond = 0.15).run().repetitions.single()

        assertEquals(2 / PI * PULL_VELOCITY, repetition.meanConcentricVelocityMetersPerSecond!!, 0.02)
        assertEquals(2 / PI * LOWER_VELOCITY, repetition.meanEccentricVelocityMetersPerSecond!!, 0.02)
    }

    @Test
    fun leavesMovementsDuringABreakInModuleDataUnmeasured() {
        val result = Lift(threeRepetitions(), missingBetween = 4_200L..4_900L).run()

        assertEquals(3, result.repetitions.size)
        assertTrue(result.hadDataGap)
        assertNull(result.repetitions[1].meanConcentricVelocityMetersPerSecond)
        val velocity = result.velocity!!
        assertTrue(velocity.missingRangesMs.isNotEmpty())
        assertTrue(velocity.approximateRangesMs.isEmpty())
        assertEquals(2 / PI * PULL_VELOCITY, result.repetitions[0].meanConcentricVelocityMetersPerSecond!!, 0.02)
        assertEquals(2 / PI * PULL_VELOCITY, result.repetitions[2].meanConcentricVelocityMetersPerSecond!!, 0.02)
    }

    @Test
    fun approximatesMovementsUntilTheNextRestCalibration() {
        val result = Lift(threeRepetitions(), unmeasuredFrom = 2_496L).run()

        assertTrue(result.hadDataGap)
        assertEquals(2 / PI * PULL_VELOCITY, result.repetitions[0].meanConcentricVelocityMetersPerSecond!!, 0.02)
        assertEquals(2 / PI * LOWER_VELOCITY, result.repetitions[0].meanEccentricVelocityMetersPerSecond!!, 0.02)
        assertTrue(result.repetitions[0].eccentricApproximate)
        assertEquals(2 / PI * PULL_VELOCITY, result.repetitions[1].meanConcentricVelocityMetersPerSecond!!, 0.02)
        assertTrue(!result.repetitions[1].concentricApproximate)
    }

    @Test
    fun keepsThePauseOnTheFloorWhenTheDetectorMistakesSettingUpForALowering() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        tracker.onPhase(OUTBOUND, 1_000)
        tracker.onPhase(REST, 2_000)
        tracker.onPhase(RETURN, 2_500)
        tracker.onPhase(REST, 3_500)
        tracker.onPhase(RETURN, 7_200)
        assertEquals(3_500L, tracker.snapshot().currentBottomPauseStartOffsetMs)
        tracker.onPhase(REST, 7_400)
        tracker.onPhase(OUTBOUND, 7_500)
        tracker.onPhase(REST, 8_500)
        tracker.onPhase(RETURN, 9_000)
        tracker.onPhase(REST, 10_000)

        val result = tracker.finish(11_000)
        assertEquals(listOf(BottomPause(3_500, 7_500)), result.bottomPauses)
        assertEquals(listOf(3_500L, 10_000L), result.repetitions.map { it.endOffsetMs })
    }

    @Test
    fun followsALoweringThatStopsOnlyBrieflyOnTheWayDown() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        tracker.onPhase(OUTBOUND, 1_000)
        tracker.onPhase(REST, 2_000)
        tracker.onPhase(RETURN, 2_500)
        tracker.onPhase(REST, 3_000)
        tracker.onPhase(RETURN, 3_200)
        tracker.onPhase(REST, 3_800)
        tracker.onPhase(OUTBOUND, 5_000)

        val result = tracker.finish(6_000)
        assertEquals(listOf(BottomPause(3_800, 5_000)), result.bottomPauses)
        assertEquals(3_800L, result.repetitions.first().endOffsetMs)
    }

    @Test
    fun startsNoPauseAtTheTopAfterATwitchOfTheBarbellHeldUp() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        tracker.onPhase(OUTBOUND, 1_400)
        tracker.onPhase(REST, 1_900)
        tracker.onPhase(RETURN, 2_300)
        tracker.onPhase(REST, 2_500)
        assertEquals(1, tracker.snapshot().repetitions.size)
        assertNull(tracker.snapshot().currentBottomPauseStartOffsetMs)
        tracker.onPhase(RETURN, 4_300)
        tracker.onPhase(REST, 5_400)
        assertEquals(5_400L, tracker.snapshot().currentBottomPauseStartOffsetMs)
        tracker.onPhase(OUTBOUND, 10_000)
        tracker.onPhase(REST, 10_500)
        tracker.onPhase(RETURN, 13_200)
        tracker.onPhase(REST, 14_400)

        val result = tracker.finish(16_000)
        assertEquals(listOf(BottomPause(5_400, 10_000)), result.bottomPauses)
        assertEquals(listOf(5_400L, 14_400L), result.repetitions.map { it.endOffsetMs })
    }

    @Test
    fun countsAPullInterruptedByATwitchDownOnce() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        tracker.onPhase(OUTBOUND, 1_000)
        tracker.onPhase(RETURN, 1_500)
        tracker.onPhase(OUTBOUND, 1_700)
        tracker.onPhase(REST, 2_200)
        tracker.onPhase(RETURN, 2_600)
        tracker.onPhase(REST, 3_600)

        val result = tracker.finish(5_000)
        assertEquals(1, result.repetitions.size)
        assertEquals(1_000L, result.repetitions.single().startOffsetMs)
        assertEquals(3_600L, result.repetitions.single().endOffsetMs)
        assertTrue(result.bottomPauses.isEmpty())
    }

    @Test
    fun keepsTheLoweringOfARepetitionWhenAShortMovementFollowsItOnTheFloor() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        tracker.onPhase(OUTBOUND, 1_000)
        tracker.onPhase(RETURN, 2_000)
        tracker.onPhase(REST, 3_000)
        tracker.onPhase(RETURN, 3_200)
        tracker.onPhase(REST, 3_400)
        tracker.onPhase(OUTBOUND, 5_000)
        tracker.onPhase(RETURN, 6_000)
        tracker.onPhase(REST, 7_000)

        val result = tracker.finish(8_000)
        assertEquals(listOf(1_000L, 5_000L), result.repetitions.map { it.startOffsetMs })
        assertEquals(listOf(3_400L, 7_000L), result.repetitions.map { it.endOffsetMs })
        assertEquals(listOf(BottomPause(3_400, 5_000)), result.bottomPauses)
    }

    @Test
    fun startsNoPauseBeforeTheFirstPullAfterATwitchOnTheFloor() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        tracker.onPhase(RETURN, 300)
        tracker.onPhase(REST, 500)
        tracker.onPhase(OUTBOUND, 2_000)
        tracker.onPhase(RETURN, 3_000)
        tracker.onPhase(REST, 4_000)

        val result = tracker.finish(5_000)
        assertEquals(1, result.repetitions.size)
        assertTrue(result.bottomPauses.isEmpty())
    }

    @Test
    fun endsTheSetWithoutAMovementOfTheBarbellLyingOnTheFloor() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        val phases = listOf(OUTBOUND to 1_000L, REST to 1_800L, RETURN to 2_200L, REST to 3_200L, OUTBOUND to 5_000L, REST to 5_200L)
        replay(tracker, phases, 7_000) { timeMs ->
            when (timeMs) {
                in 1_000..1_800 -> 3.0
                in 2_200..3_200 -> -2.0
                in 5_000..5_200 -> 0.2
                else -> 0.0
            }
        }
        assertEquals(3_200L, tracker.snapshot().currentBottomPauseStartOffsetMs)

        val result = tracker.finish(7_000)
        assertEquals(1, result.repetitions.size)
        assertTrue(result.bottomPauses.isEmpty())
    }

    @Test
    fun keepsThePauseOnTheFloorThroughAMovementMistakenForAPull() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        val phases = listOf(
            OUTBOUND to 1_000L, REST to 1_800L, RETURN to 2_200L, REST to 3_200L,
            OUTBOUND to 5_000L, RETURN to 5_200L, REST to 5_500L,
            OUTBOUND to 7_000L, REST to 7_800L, RETURN to 8_200L, REST to 9_200L,
        )
        replay(tracker, phases, 10_000) { timeMs ->
            when (timeMs) {
                in 1_000..1_800, in 7_000..7_800 -> 3.0
                in 2_200..3_200, in 8_200..9_200 -> -2.0
                in 5_000..5_200 -> 0.2
                in 5_200..5_500 -> -0.2
                else -> 0.0
            }
        }

        val result = tracker.finish(10_000)
        assertEquals(listOf(1_000L, 7_000L), result.repetitions.map { it.startOffsetMs })
        assertEquals(listOf(BottomPause(3_200, 7_000)), result.bottomPauses)
    }

    @Test
    fun undoesALongPullThatDoesNotLiftTheBarbell() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        val phases = listOf(
            OUTBOUND to 1_000L, REST to 1_800L, RETURN to 2_200L, REST to 3_200L,
            OUTBOUND to 3_300L, REST to 4_300L,
            OUTBOUND to 7_000L, REST to 7_800L, RETURN to 8_200L, REST to 9_200L,
        )
        replay(tracker, phases, 10_000) { timeMs ->
            when (timeMs) {
                in 1_000..1_800, in 7_000..7_800 -> 3.0
                in 2_200..3_200, in 8_200..9_200 -> -2.0
                in 3_200..3_600 -> 1.5
                else -> 0.0
            }
        }

        val result = tracker.finish(10_000)
        assertEquals(listOf(1_000L, 7_000L), result.repetitions.map { it.startOffsetMs })
        assertEquals(listOf(BottomPause(3_200, 7_000)), result.bottomPauses)
    }

    @Test
    fun tellsWhereTheBarbellStandsStill() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        var timeMs = 0L
        fun motion(untilMs: Long, velocity: Double, moving: Boolean) {
            while (timeMs < untilMs) {
                timeMs += SAMPLE_PERIOD_MS
                val acceleration = if (moving) timeMs % 160 / 40.0 else 0.0
                tracker.onMotion(MotionSample(timeMs, velocity, 0.0, acceleration, 0.0))
            }
        }

        motion(700, 0.0, moving = false)
        assertEquals(RestPosition.START, tracker.restingAt())
        tracker.onPhase(OUTBOUND, 700)
        motion(1_500, PULL_VELOCITY, moving = true)
        assertNull(tracker.restingAt())
        tracker.onPhase(REST, 1_500)
        motion(2_200, 0.0, moving = false)
        assertEquals(RestPosition.END, tracker.restingAt())
        tracker.onPhase(RETURN, 2_200)
        motion(3_000, -LOWER_VELOCITY, moving = true)
        assertNull(tracker.restingAt())
        tracker.onPhase(REST, 3_000)
        motion(3_700, 0.0, moving = false)
        assertEquals(RestPosition.START, tracker.restingAt())
        tracker.beginUnmeasured(3_700)
        assertNull(tracker.restingAt())
    }

    @Test
    fun countsAShortPullThatAcceleratesTheBarbell() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        val phases = listOf(OUTBOUND to 1_000L, REST to 1_300L, RETURN to 2_000L, REST to 2_600L)
        replay(tracker, phases, 4_000) { timeMs ->
            when (timeMs) {
                in 1_000..1_300 -> 2.0
                in 2_000..2_600 -> -1.5
                else -> 0.0
            }
        }

        assertEquals(1, tracker.finish(4_000).repetitions.size)
    }

    @Test
    fun countsAShortPullWhenTheLeadingModuleSentNoDataDuringIt() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        tracker.onPhase(OUTBOUND, 1_000)
        tracker.onPhase(REST, 1_200)
        tracker.onPhase(RETURN, 2_000)
        tracker.onPhase(REST, 3_000)

        assertEquals(1, tracker.finish(4_000).repetitions.size)
    }

    @Test
    fun ignoresPhasesFromBeforeCalibrationButAcceptsSlightlyEarlyOnes() {
        val stale = DeadLiftSetTracker(startedAtMs = 10_000)
        stale.onPhase(OUTBOUND, 10_000 - DeadLiftSetTracker.STALE_PHASE_MS - 1)
        assertTrue(stale.finish(12_000).repetitions.isEmpty())

        val early = DeadLiftSetTracker(startedAtMs = 10_000)
        early.onPhase(OUTBOUND, 9_900)
        val repetition = early.finish(12_000).repetitions.single()
        assertEquals(0L, repetition.startOffsetMs)
    }

    @Test
    fun showsTheCurrentPauseOnTheFloorOnly() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        assertNull(tracker.snapshot().currentBottomPauseStartOffsetMs)
        tracker.onPhase(OUTBOUND, 1_000)
        tracker.onPhase(REST, 1_800)
        assertNull(tracker.snapshot().currentBottomPauseStartOffsetMs)
        tracker.onPhase(RETURN, 2_200)
        tracker.onPhase(REST, 3_200)
        assertEquals(3_200L, tracker.snapshot().currentBottomPauseStartOffsetMs)
        assertEquals(1, tracker.snapshot().repetitions.size)
    }

    @Test
    fun mapsTheResultToTheExerciseRecordAccordingToTheTemplate() {
        val result = Lift(threeRepetitions()).run()
        val planned = SetStep(reps = 5, weightKg = 100.0)

        val full = result.toSetRecord(2, planned, TrackingSettingsStep(repCounting = true, pauseTracking = true))
        assertEquals(2, full.setNumber)
        assertEquals(5, full.plannedReps)
        assertEquals(3, full.detectedReps)
        assertEquals(result.startedAtMs, full.startedAtEpochMs)
        assertEquals(listOf(800L, 800L), full.pauses!!.map { it.durationMs })
        assertEquals(
            result.repetitions.map { it.meanConcentricVelocityMetersPerSecond },
            full.reps.map { it.meanConcentricVelocityMetersPerSecond },
        )
        assertEquals(
            result.repetitions.map { it.peakEccentricVelocityMetersPerSecond },
            full.reps.map { it.peakEccentricVelocityMetersPerSecond },
        )

        val minimal = result.toSetRecord(2, planned, TrackingSettingsStep(repCounting = false, pauseTracking = false))
        assertNull(minimal.detectedReps)
        assertNull(minimal.pauses)
        assertEquals(3, minimal.reps.size)
    }

    @Test
    fun simplifiesCurvesIntoChartsOfTheSet() {
        val result = Lift(threeRepetitions()).run()
        val charts = result.toSetCharts(3)

        assertEquals(3, charts.setNumber)
        val velocity = charts.velocity!!
        assertTrue(velocity.isDrawable)
        assertTrue(velocity.timesMs.size < result.velocity!!.timesOffsetMs.size)
        assertEquals(result.velocity.timesOffsetMs.first(), velocity.timesMs.first().toLong())
        assertEquals(result.velocity.timesOffsetMs.last(), velocity.timesMs.last().toLong())
        assertTrue(velocity.valuesOf(ChartKeys.VELOCITY)!!.max() > 0.7f)
        assertTrue(charts.acceleration!!.valuesOf(ChartKeys.COMBINED) != null)
    }

    @Test
    fun measuresEveryPullWithTheLeadingModuleOfTwo() {
        val result = Lift(threeRepetitions(), right = RightModule(velocityScale = 0.8)).run()

        assertEquals(3, result.repetitions.size)
        for (repetition in result.repetitions) {
            assertEquals(2 / PI * PULL_VELOCITY, repetition.meanConcentricVelocityMetersPerSecond!!, 0.02)
            assertEquals(2 / PI * LOWER_VELOCITY, repetition.meanEccentricVelocityMetersPerSecond!!, 0.02)
        }
        assertTrue(!result.hadDataGap)
        assertNull(result.acceleration)
    }

    @Test
    fun measuresTheTiltOfEveryPullAgainstTheBarbellOnTheFloor() {
        val result = Lift(threeRepetitions(), tilt = tiltOf(floorDegrees = 8.0, pulls = listOf(3.0, -1.5, 0.0))).run()

        val symmetries = result.repetitions.map { it.symmetry!! }
        listOf(3.0, 1.5, 0.0).zip(symmetries).forEach { (expected, symmetry) -> assertEquals(expected, symmetry.tiltDegrees, 0.02) }
        assertEquals(listOf(BodySide.RIGHT, BodySide.LEFT, null), symmetries.map { it.higherSide })
    }

    @Test
    fun takesTheTiltFromTheLeadingModule() {
        val lift = Lift(
            threeRepetitions(),
            right = RightModule(velocityScale = 0.8),
            leader = RIGHT,
            tilt = tiltOf(floorDegrees = 8.0, pulls = listOf(3.0, 3.0, 3.0)),
            rightTilt = tiltOf(floorDegrees = -2.0, pulls = listOf(-4.0, -4.0, -4.0)),
        )

        for (repetition in lift.run().repetitions) {
            assertEquals(4.0, repetition.symmetry!!.tiltDegrees, 0.02)
            assertEquals(BodySide.LEFT, repetition.symmetry.higherSide)
        }
    }

    @Test
    fun measuresNoTiltOfAPullDuringABreakInModuleData() {
        val result = Lift(threeRepetitions(), missingBetween = 4_200L..4_900L, tilt = tiltOf(floorDegrees = 0.0, pulls = listOf(2.0, 2.0, 2.0))).run()

        assertEquals(2.0, result.repetitions[0].symmetry!!.tiltDegrees, 0.02)
        assertNull(result.repetitions[1].symmetry)
        assertEquals(2.0, result.repetitions[2].symmetry!!.tiltDegrees, 0.02)
    }

    @Test
    fun showsTheLiveTiltAgainstTheBarbellOnTheFloor() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        assertNull(tracker.liveTilt())
        for (timeMs in 0L..400L step 10) tracker.onTilt(timeMs, 8.0)
        assertEquals(0.0, tracker.liveTilt()!!, 1e-9)
        tracker.onTilt(410, 11.0)
        assertEquals(3.0, tracker.liveTilt()!!, 1e-9)

        for (timeMs in 420L..2_000L step 10) tracker.onTilt(timeMs, 6.0)
        tracker.onPhase(OUTBOUND, 2_000)
        tracker.onTilt(2_010, 5.0)
        assertEquals(-1.0, tracker.liveTilt()!!, 1e-9)
    }

    @Test
    fun keepsMeasuringWithOneModuleWhenTheOtherStopsSending() {
        val lift = Lift(threeRepetitions(), right = RightModule(velocityScale = 0.8, stopsAt = 4_200))
        val result = lift.run()

        assertEquals(3, result.repetitions.size)
        assertEquals(2 / PI * PULL_VELOCITY, result.repetitions[2].meanConcentricVelocityMetersPerSecond!!, 0.02)
        assertTrue(result.hadDataGap)
        assertTrue(result.accelerationLeft != null)
        assertNull(result.accelerationRight)
        result.velocity!!.timesOffsetMs.zip(result.velocity.values).forEach { (offsetMs, value) ->
            assertEquals(lift.trueVelocity(lift.startedAtMs + offsetMs), value, 0.02)
        }
        assertTrue(lift.stillTimes.any { it - lift.startedAtMs > 6_200 })
    }

    @Test
    fun takesTheValuesOfTheSetFromTheLeadingModuleOnly() {
        val leftLed = Lift(threeRepetitions(), right = RightModule(velocityScale = 0.8)).run()
        val lift = Lift(threeRepetitions(), right = RightModule(velocityScale = 0.8), leader = RIGHT)
        val result = lift.run()

        assertEquals(3, result.repetitions.size)
        result.repetitions.zip(leftLed.repetitions).forEach { (repetition, leftRepetition) ->
            assertEquals(0.8 * 2 / PI * PULL_VELOCITY, repetition.meanConcentricVelocityMetersPerSecond!!, 0.02)
            assertEquals(0.8 * PULL_VELOCITY, repetition.peakConcentricVelocityMetersPerSecond!!, 0.02)
            assertEquals(0.8 * 2 / PI * LOWER_VELOCITY, repetition.meanEccentricVelocityMetersPerSecond!!, 0.02)
            assertEquals(
                0.8 * leftRepetition.peakAccelerationMetersPerSecondSquared,
                repetition.peakAccelerationMetersPerSecondSquared,
                1e-9,
            )
        }
        result.velocity!!.timesOffsetMs.zip(result.velocity.values).forEach { (offsetMs, value) ->
            assertEquals(0.8 * lift.trueVelocity(lift.startedAtMs + offsetMs), value, 0.02)
        }
        assertTrue(result.velocity.missingRangesMs.isEmpty())
    }

    @Test
    fun followsTheNewLeadingModuleFromTheMomentItTookOver() {
        val lift = Lift(threeRepetitions(), right = RightModule(velocityScale = 0.8), leaderChangeAt = 4_000)
        val result = lift.run()

        assertEquals(2 / PI * PULL_VELOCITY, result.repetitions[0].meanConcentricVelocityMetersPerSecond!!, 0.02)
        for (repetition in result.repetitions.drop(1)) {
            assertEquals(0.8 * 2 / PI * PULL_VELOCITY, repetition.meanConcentricVelocityMetersPerSecond!!, 0.02)
        }
        result.velocity!!.timesOffsetMs.zip(result.velocity.values).forEach { (offsetMs, value) ->
            val scale = if (offsetMs < 4_000) 1.0 else 0.8
            assertEquals(scale * lift.trueVelocity(lift.startedAtMs + offsetMs), value, 0.02)
        }
    }

    @Test
    fun recalibratesEveryModuleOnItsOwnDuringStops() {
        val lift = Lift(threeRepetitions(), right = RightModule(velocityScale = 0.8))
        lift.run()

        assertEquals(5, lift.calibrationTimes.size)
        assertEquals(5, lift.rightCalibrationTimes.size)
    }

    @Test
    fun keepsTheFloorTiltWhenTheBarbellStopsWithOneEndHeldUp() {
        val tracker = DeadLiftSetTracker(startedAtMs = 0)
        fun tiltFor(times: LongProgression, degrees: Double) = times.forEach { tracker.onTilt(it, degrees) }
        tiltFor(0L..1_000L step 10, 2.0)
        tracker.onPhase(OUTBOUND, 1_000)
        tiltFor(1_010L..2_600L step 10, 2.0)
        tracker.onPhase(RETURN, 1_600)
        tracker.onPhase(REST, 2_600)
        tiltFor(2_610L..4_000L step 10, 22.0)
        assertEquals(20.0, tracker.liveTilt()!!, 1e-9)
        tracker.onPhase(OUTBOUND, 4_000)
        tiltFor(4_010L..5_000L step 10, 2.5)
        tracker.onPhase(RETURN, 4_600)
        tracker.onPhase(REST, 5_000)

        val second = tracker.finish(6_000).repetitions[1].symmetry!!
        assertEquals(20.0, second.tiltDegrees, 1e-9)
        assertEquals(BodySide.RIGHT, second.higherSide)
    }

    @Test
    fun storesTheTiltOfEveryPullAsTheSymmetryOfTheSet() {
        val result = Lift(threeRepetitions(), tilt = tiltOf(floorDegrees = 8.0, pulls = listOf(3.04, -1.5, 0.0))).run()

        val record = result.toSetRecord(1, null, TrackingSettingsStep(symmetryTracking = true))
        val symmetry = record.symmetry!!
        assertTrue(symmetry.isTestResult)
        assertEquals(RepetitionSymmetry.ALGORITHM_VERSION, symmetry.algorithmVersion)
        assertEquals(listOf(1, 2, 3), symmetry.reps.map { it.repNumber })
        assertEquals(listOf(3.0, 1.5, 0.0), symmetry.reps.map { it.tiltDegrees })
        assertEquals(listOf(88, 94, 100), symmetry.reps.map { it.symmetryPercent })
        assertEquals(listOf(BodySide.RIGHT, BodySide.LEFT, null), symmetry.reps.map { it.dominantSide })
        assertNull(result.toSetRecord(1, null, TrackingSettingsStep(symmetryTracking = false)).symmetry)
    }

    @Test
    fun storesTheAccelerationOfBothSidesWithSidesAssigned() {
        val both = Lift(threeRepetitions(), right = RightModule(velocityScale = 0.8)).run().toSetCharts(1).acceleration!!
        assertTrue(both.isDrawable)
        assertTrue(both.valuesOf(ChartKeys.LEFT) != null && both.valuesOf(ChartKeys.RIGHT) != null)
        assertNull(both.valuesOf(ChartKeys.COMBINED))

        val leftOnly = Lift(threeRepetitions(), right = RightModule(velocityScale = 0.8, stopsAt = 4_200)).run().toSetCharts(1).acceleration!!
        assertTrue(leftOnly.valuesOf(ChartKeys.LEFT) != null)
        assertNull(leftOnly.valuesOf(ChartKeys.RIGHT))
    }

    @Test
    fun rejectsSidesThatDoNotNameItsModules() {
        assertThrows(IllegalArgumentException::class.java) {
            DeadLiftSetTracker(0, listOf(LEFT, RIGHT), SideAssignment(LEFT, "other", SideAssignment.Method.MANUAL))
        }
        assertThrows(IllegalArgumentException::class.java) { DeadLiftSetTracker(0, listOf(LEFT, LEFT)) }
    }

    private data class Segment(val phase: MovementPhase, val durationMs: Long, var startMs: Long = 0)

    /** Second module, on the right end of the barbell, whose end rises [velocityScale] times as fast. */
    private data class RightModule(val velocityScale: Double, val stopsAt: Long? = null)

    /**
     * Tilt measured by a module: [floorDegrees] while the barbell rests, changing in the middle of the n-th pull by
     * pulls[n] and of every lowering by [LOWERING_TILT].
     */
    private data class TiltProfile(val floorDegrees: Double, val pulls: List<Double>)

    private fun tiltOf(floorDegrees: Double, pulls: List<Double>) = TiltProfile(floorDegrees, pulls)

    /** Synthetic deadlift: velocity is a half sine in every movement, phases are reported 700 ms late. */
    private class Lift(
        private val segments: List<Segment>,
        private val driftPerSecond: Double = 0.0,
        /** The module's velocity error grows by [DRIFT_BURST_PER_SECOND] in this range and then stays. */
        private val driftBurst: LongRange = LongRange.EMPTY,
        private val missingBetween: LongRange = LongRange.EMPTY,
        private val unmeasuredFrom: Long? = null,
        private val right: RightModule? = null,
        private val leader: String = LEFT,
        /** Offset from the set start at which the right module takes over the lead. */
        private val leaderChangeAt: Long? = null,
        private val tilt: TiltProfile? = null,
        private val rightTilt: TiltProfile? = null,
        val startedAtMs: Long = 1_000_000,
    ) {
        val calibrationTimes = mutableListOf<Long>()
        val calibrationZeroPoints = mutableListOf<ZeroPoint?>()
        val zeroPoints = mutableListOf<ZeroPoint>()
        val rightCalibrationTimes = mutableListOf<Long>()
        val stillTimes = mutableListOf<Long>()

        init {
            var startMs = startedAtMs
            for (segment in segments) {
                segment.startMs = startMs
                startMs += segment.durationMs
            }
        }

        private val endMs = segments.last().let { it.startMs + it.durationMs }

        fun segmentAt(timeMs: Long): Segment = segments.last { it.startMs <= timeMs }

        fun trueVelocity(timeMs: Long): Double {
            val segment = segmentAt(timeMs)
            val progress = (timeMs - segment.startMs).toDouble() / segment.durationMs
            return when (segment.phase) {
                OUTBOUND -> PULL_VELOCITY * sin(PI * progress)
                RETURN -> -LOWER_VELOCITY * sin(PI * progress)
                else -> 0.0
            }
        }

        private fun trueAcceleration(timeMs: Long): Double {
            val segment = segmentAt(timeMs)
            val progress = (timeMs - segment.startMs).toDouble() / segment.durationMs
            val durationS = segment.durationMs / 1_000.0
            return when (segment.phase) {
                OUTBOUND -> PULL_VELOCITY * PI / durationS * cos(PI * progress)
                RETURN -> -LOWER_VELOCITY * PI / durationS * cos(PI * progress)
                else -> 0.0
            }
        }

        fun run(): DeadLiftSetResult {
            val tracker = if (right == null) {
                DeadLiftSetTracker(startedAtMs)
            } else {
                DeadLiftSetTracker(startedAtMs, listOf(LEFT, RIGHT), SideAssignment(LEFT, RIGHT, SideAssignment.Method.MANUAL), leader)
            }
            val leftId = if (right == null) DeadLiftSetTracker.SINGLE_DEVICE else LEFT
            val pending = segments.drop(1).toMutableList()
            var timeMs = startedAtMs
            while (timeMs <= endMs) {
                while (pending.isNotEmpty() && pending.first().startMs + LAG_MS <= timeMs) {
                    val segment = pending.removeAt(0)
                    tracker.onPhase(segment.phase, segment.startMs)
                }
                val offsetMs = timeMs - startedAtMs
                if (offsetMs == unmeasuredFrom) tracker.beginUnmeasured(timeMs, leftId)
                if (offsetMs == leaderChangeAt) tracker.changeLeader(RIGHT, timeMs)
                if (right != null && (right.stopsAt == null || offsetMs < right.stopsAt)) {
                    tracker.onMotion(sample(timeMs, right.velocityScale), RIGHT)
                    rightTilt?.let { tracker.onTilt(timeMs, tiltAt(it, timeMs), RIGHT) }
                    if (tracker.takeRestCalibration(RIGHT)) rightCalibrationTimes += timeMs
                }
                if (offsetMs in missingBetween) {
                    timeMs += SAMPLE_PERIOD_MS
                    continue
                }
                tracker.onMotion(sample(timeMs, 1.0), leftId)
                tilt?.let { tracker.onTilt(timeMs, tiltAt(it, timeMs), leftId) }
                if (tracker.isStillAtRest) stillTimes += timeMs
                if (tracker.takeRestCalibration(leftId)) {
                    calibrationTimes += timeMs
                    calibrationZeroPoints += tracker.zeroPoint(leftId)
                }
                tracker.zeroPoint(leftId)?.takeIf { it != zeroPoints.lastOrNull() }?.let { zeroPoints += it }
                timeMs += SAMPLE_PERIOD_MS
            }
            return tracker.finish(endMs)
        }

        private fun sample(timeMs: Long, scale: Double): MotionSample {
            val offsetMs = timeMs - startedAtMs
            return MotionSample(
                timeMs = timeMs,
                velocity = scale * trueVelocity(timeMs) + driftPerSecond * offsetMs / 1_000.0 + burstDrift(offsetMs),
                accelerationX = 0.0,
                accelerationY = scale * trueAcceleration(timeMs),
                accelerationZ = 0.0,
            )
        }

        private fun tiltAt(profile: TiltProfile, timeMs: Long): Double {
            val segment = segmentAt(timeMs)
            val progress = (timeMs - segment.startMs).toDouble() / segment.durationMs
            val change = when (segment.phase) {
                OUTBOUND -> profile.pulls[segments.filter { it.phase == OUTBOUND }.indexOf(segment)]
                RETURN -> LOWERING_TILT
                else -> 0.0
            }
            return profile.floorDegrees + change * sin(PI * progress)
        }

        private fun burstDrift(offsetMs: Long): Double {
            if (driftBurst.isEmpty() || offsetMs < driftBurst.first) return 0.0
            return DRIFT_BURST_PER_SECOND * (minOf(offsetMs, driftBurst.last) - driftBurst.first) / 1_000.0
        }
    }

    private fun threeRepetitions(): List<Segment> = listOf(Segment(REST, 1_000)) +
        (1..3).flatMap {
            listOf(
                Segment(OUTBOUND, 800),
                Segment(REST, 400),
                Segment(RETURN, 1_000),
                Segment(REST, if (it == 3) 2_000 else 800),
            )
        }

    /**
     * One pull of [FALSE_STOP_PEAK] m/s lasting 1 s, which the phase detector ends with a stop at 60 % of it while
     * the barbell still rises, and reports 600 ms late.
     */
    private fun pullWithAFalseStopAtTheTop(driftPerSecond: Double): DeadLiftSetResult {
        val tracker = DeadLiftSetTracker(0)
        var timeMs = 0L
        fun velocity(t: Long) = if (t in 1_000L..2_000L) FALSE_STOP_PEAK * sin(PI * (t - 1_000) / 1_000.0) else 0.0
        fun acceleration(t: Long) = if (t in 1_000L..2_000L) FALSE_STOP_PEAK * PI * cos(PI * (t - 1_000) / 1_000.0) else 0.0
        fun feedUntil(endMs: Long) {
            while (timeMs < endMs) {
                timeMs += SAMPLE_PERIOD_MS
                tracker.onMotion(MotionSample(timeMs, velocity(timeMs) + driftPerSecond * timeMs / 1_000.0, 0.0, acceleration(timeMs), 0.0))
            }
        }
        feedUntil(1_000)
        tracker.onPhase(OUTBOUND, 1_000)
        feedUntil(2_200)
        tracker.onPhase(REST, 1_600)
        feedUntil(3_000)
        return tracker.finish(3_000)
    }

    /** [phases] reported [LAG_MS] late, with samples of one module whose vertical acceleration is [acceleration]. */
    private fun replay(tracker: DeadLiftSetTracker, phases: List<Pair<MovementPhase, Long>>, endMs: Long, acceleration: (Long) -> Double) {
        val pending = phases.toMutableList()
        var timeMs = tracker.startedAtMs
        var velocity = 0.0
        while (timeMs <= endMs) {
            while (pending.isNotEmpty() && pending.first().second + LAG_MS <= timeMs) {
                val (phase, atMs) = pending.removeAt(0)
                tracker.onPhase(phase, atMs)
            }
            val accelerationY = acceleration(timeMs)
            velocity = if (accelerationY == 0.0) 0.0 else velocity + accelerationY * SAMPLE_PERIOD_MS / 1_000.0
            tracker.onMotion(MotionSample(timeMs, velocity, 0.0, accelerationY, 0.0))
            timeMs += SAMPLE_PERIOD_MS
        }
        pending.forEach { (phase, atMs) -> tracker.onPhase(phase, atMs) }
    }

    /** Repetitions whose stops are shorter than the phase delay and than the still window of a rest calibration. */
    private fun shortStops(): List<Segment> = listOf(Segment(REST, 1_000)) +
        (1..3).flatMap {
            listOf(
                Segment(OUTBOUND, 800),
                Segment(REST, 300),
                Segment(RETURN, 1_000),
                Segment(REST, if (it == 3) 2_000 else 300),
            )
        }

    private companion object {
        const val FALSE_STOP_PEAK = 1.4
        const val PULL_VELOCITY = 0.8
        const val LOWER_VELOCITY = 0.6
        const val LAG_MS = 700L
        const val SAMPLE_PERIOD_MS = 16L
        const val DRIFT_BURST_PER_SECOND = 2.0
        const val LOWERING_TILT = 6.0
        const val LEFT = "AA:00:00:00:00:01"
        const val RIGHT = "AA:00:00:00:00:02"
    }
}
