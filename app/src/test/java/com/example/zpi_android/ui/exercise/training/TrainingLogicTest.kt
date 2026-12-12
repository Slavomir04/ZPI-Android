package com.example.zpi_android.ui.exercise.training

import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.RepSymmetryRecord
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.session.Repetition
import com.example.zpi_android.domain.exercise.session.RepetitionSymmetry
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.ui.exercise.tilt
import com.example.zpi_android.ui.exercise.tiltRatingLabel
import com.example.zpi_android.ui.exercise.tiltText
import com.example.zpi_android.ui.exercise.tiltThresholdsText
import java.util.Locale
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrainingLogicTest {
    private val settings = TrackingSettingsStep(pauseTracking = true, prepCountdownSeconds = 5)
    private val template = ExerciseTemplate(
        id = "template",
        userId = "user",
        name = "Martwy ciąg",
        sequenceJson = listOf(settings, SetStep(reps = 5, weightKg = 100.0), SetStep(reps = 3, weightKg = 120.0)),
        createdAt = Instant.fromEpochMilliseconds(0),
    )

    @Test
    fun startsAnExerciseInProgressWithASnapshotOfTheTemplate() {
        val exercise = newTrainingExercise(template, template.trainingPlan(), startedAtMs = 10_000)

        assertNull(exercise.id)
        assertEquals("template", exercise.templateId)
        assertEquals("Martwy ciąg", exercise.name)
        assertEquals(Exercise.Status.IN_PROGRESS, exercise.status)
        assertEquals(Instant.fromEpochMilliseconds(10_000), exercise.startedAt)
        val result = exercise.result!!
        assertEquals(10_000L, result.startedAtEpochMs)
        assertEquals(settings, result.template.settings)
        assertEquals(listOf(SetStep(5, 100.0), SetStep(3, 120.0)), result.template.plannedSets)
        assertEquals(emptyList<SetRecord>(), result.sets)
    }

    @Test
    fun addsSetsInOrderAndReplacesARecordedSetWithTheSameNumber() {
        val started = newTrainingExercise(template, template.trainingPlan(), startedAtMs = 10_000)

        val first = started.withRecordedSet(set(1, reps = 5), nowMs = 20_000)
        val second = first.withRecordedSet(set(2, reps = 3), nowMs = 30_000)
        val replaced = second.withRecordedSet(set(2, reps = 2), nowMs = 25_000)

        assertEquals(listOf(1, 2), second.result!!.sets.map { it.setNumber })
        assertEquals(listOf(5, 2), replaced.result!!.sets.map { it.detectedReps })
        assertEquals(Instant.fromEpochMilliseconds(30_000), replaced.updatedAt)
    }

    @Test
    fun finishesTheExerciseWithTheEndTime() {
        val exercise = newTrainingExercise(template, template.trainingPlan(), startedAtMs = 10_000)
            .withRecordedSet(set(1, reps = 5), nowMs = 20_000)

        val finished = exercise.finished(nowMs = 40_000)

        assertEquals(Exercise.Status.FINISHED, finished.status)
        assertEquals(Instant.fromEpochMilliseconds(40_000), finished.endedAt)
        assertEquals(40_000L, finished.result!!.finishedAtEpochMs)
        assertEquals(Instant.fromEpochMilliseconds(40_000), finished.updatedAt)
    }

    @Test
    fun averagesOnlyMeasuredRepetitionVelocities() {
        val repetitions = listOf(
            Repetition(1, 0, 2_000, 0.5, 0.8, 3.0, meanEccentricVelocityMetersPerSecond = 0.3),
            Repetition(2, 3_000, 5_000, null, null, 2.5, meanEccentricVelocityMetersPerSecond = 0.5),
            Repetition(3, 6_000, 8_000, 0.4, 0.7, 2.8),
        )

        assertEquals(0.45, repetitions.meanConcentricVelocity()!!, 1e-9)
        assertEquals(0.4, repetitions.meanEccentricVelocity()!!, 1e-9)
        assertNull(repetitions.take(0).meanConcentricVelocity())
        assertNull(repetitions.take(0).meanEccentricVelocity())
    }

    @Test
    fun showsDirectionOnlyAboveTheStillSpeed() {
        assertEquals(MovementDirection.UP, directionOf(0.4))
        assertEquals(MovementDirection.DOWN, directionOf(-0.4))
        assertEquals(MovementDirection.STILL, directionOf(STILL_SPEED_METERS_PER_SECOND))
        assertEquals(MovementDirection.STILL, directionOf(-0.01))
    }

    @Test
    fun correctsRepsAndWeightOfARecordedSet() {
        val corrected = set(1, reps = 5).withCorrection(reps = 4, weightKg = 90.0)

        assertEquals(5, corrected.detectedReps)
        assertEquals(4, corrected.effectiveReps)
        assertEquals(90.0, corrected.effectiveWeightKg!!, 0.0)
    }

    @Test
    fun keepsTheModulesOfTheSessionWhileTheyAreConnected() {
        assertEquals(listOf("B"), chooseModules(connected = listOf("A", "B"), inSession = listOf("B"), required = 1))
        assertEquals(listOf("A"), chooseModules(connected = listOf("A", "C"), inSession = listOf("B"), required = 1))
        assertEquals(listOf("B", "A"), chooseModules(connected = listOf("A", "B", "C"), inSession = listOf("B"), required = 2))
        assertEquals(listOf("C"), chooseModules(connected = listOf("C"), inSession = listOf("A", "B"), required = 2))
    }

    @Test
    fun keepsTheLastSidesOfTheExercise() {
        val sides = SideAssignment("AA:01", "BB:02", SideAssignment.Method.MANUAL)
        val exercise = newTrainingExercise(template, template.trainingPlan(), startedAtMs = 10_000)
            .withRecordedSet(set(1, reps = 5), nowMs = 20_000, sides = sides)
            .withRecordedSet(set(2, reps = 3), nowMs = 30_000)

        assertEquals(sides, exercise.result!!.sideAssignment)
    }

    @Test
    fun movesTheBubbleTowardsTheHigherEnd() {
        assertEquals(0f, levelOffset(null), 0f)
        assertEquals(0f, levelOffset(0.0), 0f)
        assertEquals(-0.25f, levelOffset(-2.5), 1e-6f)
        assertEquals(1f, levelOffset(14.0), 0f)
        assertEquals(listOf(-0.25f, 0.25f, -0.5f, 0.5f), LEVEL_MARKS)
    }

    @Test
    fun describesTheTiltOfARepetition() = inPolish {
        assertEquals("lewy koniec wyżej o 4,1 cm (1,8°)", tiltText(RepetitionSymmetry(1.8, BodySide.LEFT)))
        assertEquals("prawy koniec wyżej o 13 cm (5,6°)", tiltText(RepetitionSymmetry(5.6, BodySide.RIGHT)))
        assertEquals("oba końce równo", tiltText(RepetitionSymmetry(0.0, null)))
        assertEquals("lekko krzywo", tiltRatingLabel(RepetitionSymmetry(3.0, BodySide.LEFT).rating))
        assertEquals("do 2,5° równo, do 5° lekko krzywo", tiltThresholdsText())
    }

    @Test
    fun readsTheTiltOnlyFromRecordsOfTheTiltComparison() {
        assertEquals(RepetitionSymmetry(2.4, BodySide.RIGHT), RepSymmetryRecord(1, 90, BodySide.RIGHT, 2.4).tilt())
        assertNull(RepSymmetryRecord(1, 86, BodySide.RIGHT).tilt())
    }

    @Test
    fun shortensModuleAddresses() {
        assertEquals("…3F:A1", shortDeviceId("D4:8A:FC:12:3F:A1"))
        assertEquals("module", shortDeviceId("module"))
    }

    private fun inPolish(block: () -> Unit) {
        val original = Locale.getDefault(Locale.Category.FORMAT)
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("pl-PL"))
            block()
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original)
        }
    }

    private fun set(number: Int, reps: Int) = SetRecord(
        setNumber = number,
        detectedReps = reps,
        startedAtEpochMs = 10_000L + number * 1_000,
        durationMs = 20_000,
    )
}
