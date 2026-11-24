package com.example.zpi_android.ui.statistics

import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.RepSymmetryRecord
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SymmetryRecord
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.ui.history.dayLabel
import com.example.zpi_android.ui.history.groupByDay
import com.example.zpi_android.ui.history.isVisibleInHistory
import com.example.zpi_android.ui.history.rowSummary
import com.example.zpi_android.ui.history.startedAtEpochMs
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatisticsAndHistoryLogicTest {

    private val zone = ZoneId.of("Europe/Warsaw")
    private val today = LocalDate.of(2026, 10, 27)
    private val now = at(today, 12)

    private fun at(date: LocalDate, hour: Int) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun entry(
        id: String,
        date: LocalDate,
        template: String = "squat",
        name: String = "Przysiad",
        sets: List<SetRecord> = listOf(set(1, reps = 8, weight = 60.0)),
        status: Exercise.Status = Exercise.Status.FINISHED,
        withResult: Boolean = true,
        settings: TrackingSettingsStep = TrackingSettingsStep(repCounting = true),
        simulated: Boolean = false,
    ): Exercise {
        val start = at(date, 18)
        return Exercise(
            id = id,
            name = name,
            templateId = template,
            createdAt = Instant.fromEpochMilliseconds(start),
            status = status,
            result = if (withResult) {
                ExerciseResult(
                    template = TemplateSnapshot(template, name, settings, listOf(SetStep(8, 60.0))),
                    simulated = simulated,
                    startedAtEpochMs = start,
                    sets = sets,
                )
            } else {
                null
            },
        )
    }

    private fun set(number: Int, reps: Int, weight: Double, planned: Int = reps, corrected: Int? = null, symmetry: List<Int>? = null) = SetRecord(
        setNumber = number, plannedReps = planned, plannedWeightKg = weight, detectedReps = reps, correctedReps = corrected,
        startedAtEpochMs = 0, durationMs = 30_000,
        symmetry = symmetry?.let { values -> SymmetryRecord("test", true, values.mapIndexed { i, p -> RepSymmetryRecord(i + 1, p) }) },
    )

    @Test
    fun exercisesWithoutRecordedSetsAreHidden() {
        assertTrue(entry("a", today).isVisibleInHistory())
        assertFalse(entry("b", today, sets = emptyList(), status = Exercise.Status.CANCELED).isVisibleInHistory())
        assertFalse(entry("c", today, sets = emptyList(), status = Exercise.Status.IN_PROGRESS).isVisibleInHistory())
        assertFalse(entry("d", today, withResult = false).isVisibleInHistory())
        assertFalse(entry("e", today, withResult = false, status = Exercise.Status.CREATED).isVisibleInHistory())
        assertTrue(entry("f", today, status = Exercise.Status.CANCELED).isVisibleInHistory())
    }

    @Test
    fun daysAreNewestFirstWithTodayYesterdayAndDateLabels() {
        val days = listOf(entry("old", today.minusDays(6)), entry("t", today), entry("y", today.minusDays(1))).groupByDay(now, zone)
        assertEquals(listOf("Dziś", "Wczoraj", "środa, 21 października"), days.map { it.label })
        assertEquals("piątek, 31 grudnia 2027", dayLabel(LocalDate.of(2027, 12, 31), today))
    }

    @Test
    fun sameStartTimeHasStableOrderByExerciseId() {
        val days = listOf(entry("b", today), entry("a", today)).groupByDay(now, zone)
        assertEquals(listOf("a", "b"), days.single().entries.map { it.id })
    }

    @Test
    fun historyAndStatisticsUseStoredStartInsteadOfCreationOrResultStart() {
        val storedDate = today.minusDays(2)
        val storedStart = at(storedDate, 18)
        val exercise = entry("a", today.minusDays(40)).copy(
            name = "Saved name",
            startedAt = Instant.fromEpochMilliseconds(storedStart),
        )

        assertEquals(storedStart, exercise.startedAtEpochMs)
        assertEquals(storedStart, exercise.copy(result = null).startedAtEpochMs)
        assertEquals(storedDate, listOf(exercise).groupByDay(now, zone).single().date)
        assertEquals(listOf(exercise), StatisticsCalculator.inRange(listOf(exercise), StatsRange.DAYS_30, now, zone))
        assertEquals("Saved name", StatisticsCalculator.templateOptions(listOf(exercise)).single().name)
    }

    @Test
    fun rowSumsIncludeCorrectionsAndFlagSetsToCheck() {
        val summary = entry("a", today, sets = listOf(set(1, reps = 10, weight = 50.0, planned = 8), set(2, reps = 7, weight = 50.0, planned = 8, corrected = 8))).rowSummary()
        assertEquals(2, summary.sets)
        assertEquals(18, summary.reps)
        assertEquals(900.0, summary.volumeKg!!, 0.0)
        assertTrue(summary.needsRepsCheck)
        assertFalse(entry("b", today).rowSummary().needsRepsCheck)
    }

    @Test
    fun rangeCountsCalendarDaysAndSkipsTrainingsWithoutSets() {
        val list = listOf(
            entry("in", today.minusDays(29)),
            entry("out", today.minusDays(30)),
            entry("noSets", today, sets = emptyList()),
            entry("noResult", today, withResult = false),
        )
        assertEquals(listOf("in"), StatisticsCalculator.inRange(list, StatsRange.DAYS_30, now, zone).map { it.id })
        assertEquals(listOf("in", "out"), StatisticsCalculator.inRange(list, StatsRange.ALL, now, zone).map { it.id })
    }

    @Test
    fun overviewHasEveryWeekOfRangeIncludingEmptyOnes() {
        val list = listOf(
            entry("w1", LocalDate.of(2026, 10, 1), sets = listOf(set(1, 8, 60.0), set(2, 8, 60.0))),
            entry("w4", LocalDate.of(2026, 10, 20)),
            entry("w4b", LocalDate.of(2026, 10, 22), simulated = true),
        )
        val overview = StatisticsCalculator.overview(StatisticsCalculator.inRange(list, StatsRange.DAYS_30, now, zone), StatsRange.DAYS_30, now, zone)
        assertEquals(3, overview.trainings)
        assertEquals(4, overview.sets)
        assertEquals(32, overview.reps)
        assertEquals(1920.0, overview.volumeKg!!, 0.0)
        assertEquals(listOf(28 to 9, 5 to 10, 12 to 10, 19 to 10, 26 to 10), overview.weeks.map { it.weekStart.dayOfMonth to it.weekStart.monthValue })
        assertEquals(listOf(1, 0, 0, 2, 0), overview.weeks.map { it.trainings })
        assertEquals(960.0, overview.weeks[0].volumeKg, 0.0)
        assertTrue(overview.includesSimulated)
    }

    @Test
    fun templateProgressIsChronologicalWithBestResultAndChange() {
        val list = listOf(
            entry("b2", today.minusDays(2), template = "bench", name = "Wyciskanie", settings = TrackingSettingsStep(symmetryTracking = true),
                sets = listOf(set(1, 8, 55.0, symmetry = listOf(90, 92)))),
            entry("s1", today.minusDays(10)),
            entry("b1", today.minusDays(9), template = "bench", name = "Wyciskanie", settings = TrackingSettingsStep(symmetryTracking = true),
                sets = listOf(set(1, 8, 50.0, symmetry = listOf(80, 84)))),
        )
        val options = StatisticsCalculator.templateOptions(list)
        assertEquals(listOf("bench", "squat"), options.map { it.templateId })
        assertEquals(2, options.first().trainings)

        val progress = StatisticsCalculator.progress(list, "bench")!!
        assertEquals(listOf("b1", "b2"), progress.points.map { it.exerciseId })
        assertEquals(55.0, progress.bestWeightKg!!, 0.0)
        assertEquals(440.0, progress.bestVolumeKg!!, 0.0)
        assertEquals(10.0, progress.volumeChangePercent!!, 1e-9)
        assertEquals(listOf(82.0, 91.0), progress.points.map { it.symmetryPercent })
        assertTrue(progress.symmetryIsTest)
        assertNull(StatisticsCalculator.progress(list, "brak"))
        assertNull(StatisticsCalculator.progress(list, "squat")!!.volumeChangePercent)
    }
}
