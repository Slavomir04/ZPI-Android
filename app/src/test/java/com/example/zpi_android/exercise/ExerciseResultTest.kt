package com.example.zpi_android.exercise

import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.ChartValues
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.SetCharts
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.RepSymmetryRecord
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SymmetryRecord
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.totals
import com.example.zpi_android.domain.exercise.withSet
import com.example.zpi_android.domain.pagination.Page
import java.util.UUID
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wynik ćwiczenia (Exercise.result → kolumna result_json): korekty, agregaty i zapis przez repozytorium.
 * Repozytorium to atrapa, która przechowuje `result` zgodnie z kontraktem [IExerciseRepository].
 */
@OptIn(ExperimentalTime::class)
class ExerciseResultTest {

    private val snapshot = TemplateSnapshot("t", "Wyciskanie", TrackingSettingsStep(symmetryTracking = true), listOf(SetStep(8, 60.0), SetStep(8, 60.0)))

    private val set1 = SetRecord(
        setNumber = 1, plannedReps = 8, plannedWeightKg = 60.0, detectedReps = 7, startedAtEpochMs = 0, durationMs = 40_000,
        pauses = listOf(PauseRecord(1_000, 2_000)), peakAccelerationMs2 = 5f,
        symmetry = SymmetryRecord("x", true, listOf(RepSymmetryRecord(1, 90, BodySide.LEFT), RepSymmetryRecord(2, 80, BodySide.RIGHT))),
    )
    private val set2 = SetRecord(
        setNumber = 2, plannedReps = 8, plannedWeightKg = 60.0, detectedReps = 8, correctedReps = 9, correctedWeightKg = 62.5,
        startedAtEpochMs = 0, durationMs = 30_000, pauses = emptyList(), peakAccelerationMs2 = 6f,
        symmetry = SymmetryRecord("x", true, listOf(RepSymmetryRecord(1, 90, BodySide.RIGHT))),
    )
    private val result = ExerciseResult(template = snapshot, startedAtEpochMs = 1_000, finishedAtEpochMs = 101_000, sets = listOf(set1, set2))

    @Test
    fun `korekta ma pierwszenstwo, a wartosc wykryta zostaje zachowana`() {
        assertEquals(9, set2.effectiveReps)
        assertEquals(8, set2.detectedReps)
        assertEquals(62.5, set2.effectiveWeightKg!!, 0.0)
        assertTrue(set2.isRepsCorrected && set2.isWeightCorrected)
        assertFalse(set1.isRepsCorrected)
    }

    @Test
    fun `podniesiony ciezar to suma powtorzen razy ciezar, nie maksymalny ciezar`() {
        assertEquals(420.0, set1.volumeKg!!, 0.0)
        assertEquals(562.5, set2.volumeKg!!, 0.0)
        assertEquals(982.5, result.totals().totalVolumeKg!!, 0.0)
    }

    @Test
    fun `agregaty cwiczenia`() {
        val totals = result.totals()
        assertEquals(2, totals.setCount)
        assertEquals(16, totals.totalReps)
        assertEquals(70_000L, totals.totalSetDurationMs)
        assertEquals(100_000L, totals.exerciseDurationMs)
        assertEquals(2_000L, totals.totalPauseMs)
        assertEquals(6f, totals.maxAccelerationMs2!!, 0f)
        // Średnia ze wszystkich powtórzeń (90, 80, 90), bez względu na stronę przewagi.
        assertEquals(86.67, totals.meanSymmetryPercent!!, 0.01)
        assertTrue(totals.symmetryIsTest)
        assertEquals(85.0, set1.symmetry!!.meanPercent!!, 0.0)
    }

    @Test
    fun `nie mierzono to null, a nie zero`() {
        val empty = SetRecord(1, startedAtEpochMs = 0, durationMs = 1_000)
        assertNull(empty.effectiveReps)
        assertNull(empty.volumeKg)
        assertNull(empty.totalPauseMs)
        val totals = result.copy(sets = listOf(empty)).totals()
        assertNull(totals.totalReps)
        assertNull(totals.meanSymmetryPercent)
    }

    @Test
    fun `updateResult zapisuje wynik i nie gubi wykresow`() = runBlocking {
        val repository = MockExerciseRepository()
        val template = ExerciseTemplate("t", "me", name = "Wyciskanie", sequenceJson = TrainingPlan(listOf(SetStep())).toSequence(), createdAt = Instant.fromEpochMilliseconds(0))
        val charts = ExerciseCharts(sets = listOf(SetCharts(setNumber = 1, velocity = ChartData(timesMs = listOf(0, 120), series = listOf(ChartValues(ChartKeys.VELOCITY, listOf(0f, 0.8f)))))))
        val id = repository.upsert(
            Exercise(name = "Wyciskanie", exerciseTemplate = template, data = ExerciseData(charts), result = result,
                status = Exercise.Status.FINISHED, createdAt = Instant.fromEpochMilliseconds(0)),
        )
        val corrected = result.withSet(set1.copy(correctedReps = 8))
        repository.updateResult(id, corrected)
        val stored = repository.getById(id)!!
        assertEquals(8, stored.result!!.sets.first().effectiveReps)
        assertEquals(charts, stored.data!!.charts)
        assertEquals(17, stored.result!!.totals().totalReps)
    }

    /** Atrapa IExerciseRepository przechowująca `result` (odpowiednik kolumny result_json). */
    private class MockExerciseRepository : IExerciseRepository {
        val store = MutableStateFlow<Map<String, Exercise>>(emptyMap())
        override suspend fun upsert(exercise: Exercise): String {
            require(exercise.createdAt <= exercise.updatedAt)
            val id = exercise.id ?: UUID.randomUUID().toString()
            store.update { it + (id to exercise.copy(id = id)) }
            return id
        }
        override suspend fun getById(id: String) = store.value[id]
        override suspend fun getAll() = store.value.values.toList()
        override suspend fun search(filter: ExerciseFilter, limit: Int, offset: Int) =
            store.value.values.toList().let { Page(it.drop(offset).take(limit), limit, offset, it.size.toLong()) }
        override fun observeById(id: String): Flow<Exercise?> = store.map { it[id] }
        override fun observeAll(): Flow<List<Exercise>> = store.map { it.values.toList() }
        override fun observeSearch(filter: ExerciseFilter, limit: Int, offset: Int) = observeAll().map { exercises ->
            Page(exercises.drop(offset).take(limit), limit, offset, exercises.size.toLong())
        }
        override suspend fun deleteById(id: String) { store.update { it - id } }
    }
}
