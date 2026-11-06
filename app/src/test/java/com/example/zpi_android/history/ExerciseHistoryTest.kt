package com.example.zpi_android.history

import com.example.zpi_android.data.exercise.ExerciseHistory
import com.example.zpi_android.data.exercise.RecentExerciseResults
import com.example.zpi_android.data.exercise.SimulatedHistoryStore
import com.example.zpi_android.data.simulation.SimulatedHistoryGenerator
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.pagination.Page
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Źródło historii: łączenie bazy (atrapa repozytorium), wyników z pamięci i danych z generatora
 * oraz kierowanie korekt we właściwe miejsce.
 */
@OptIn(ExperimentalTime::class)
class ExerciseHistoryTest {

    private val zone = ZoneId.of("Europe/Warsaw")
    private val now = LocalDate.of(2026, 10, 27).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private val repository = MockExerciseRepository()
    private val recent = RecentExerciseResults()
    private val generated = SimulatedHistoryStore(isEnabled = true, nowEpochMs = { now }, zone = { zone })
    private val history = ExerciseHistory(repository, recent, generated)

    private val template = ExerciseTemplate("t1", "me", name = "Przysiad", sequenceJson = TrainingPlan(listOf(SetStep(8, 60.0))).toSequence(), createdAt = Instant.fromEpochMilliseconds(0))

    private fun result(startedAt: Long, reps: Int = 8) = ExerciseResult(
        template = TemplateSnapshot("t1", "Przysiad", TrackingSettingsStep(), listOf(SetStep(8, 60.0))),
        startedAtEpochMs = startedAt,
        finishedAtEpochMs = startedAt + 60_000,
        sets = listOf(SetRecord(1, plannedReps = 8, plannedWeightKg = 60.0, detectedReps = reps, startedAtEpochMs = startedAt, durationMs = 30_000)),
    )

    private fun exercise(id: String, createdAt: Long, result: ExerciseResult? = null, deleted: Boolean = false) = Exercise(
        id = id,
        name = "Przysiad",
        exerciseTemplate = if (deleted) template.copy(deletedAt = Instant.fromEpochMilliseconds(1)) else template,
        result = result,
        status = Exercise.Status.FINISHED,
        createdAt = Instant.fromEpochMilliseconds(createdAt),
    )

    @Test
    fun `wynik z pamieci uzupelnia wiersz z bazy, a lista jest od najnowszego`() = runBlocking<Unit> {
        repository.put(exercise("a", createdAt = 1_000))
        repository.put(exercise("b", createdAt = 5_000, result = result(5_000)))
        recent.put("a", result(9_000, reps = 7))

        val entries = history.observeAll().first()
        assertEquals(listOf("a", "b"), entries.map { it.exerciseId }) // „a” ma wynik z 9 000 ms – nowszy
        assertEquals(7, entries.first().result!!.sets.single().effectiveReps)
        assertEquals(9_000L, entries.first().startedAtEpochMs)
        assertFalse(entries.first().isSimulated)
    }

    @Test
    fun `trening bez wyniku zostaje na liscie z data utworzenia`() = runBlocking<Unit> {
        repository.put(exercise("old", createdAt = 3_000))
        val entry = history.observeAll().first().single()
        assertNull(entry.result)
        assertEquals(3_000L, entry.startedAtEpochMs)
    }

    @Test
    fun `trening z usunietego szablonu jest oznaczony`() = runBlocking<Unit> {
        repository.put(exercise("d", createdAt = 1_000, result = result(1_000), deleted = true))
        assertTrue(history.observeAll().first().single().templateDeleted)
    }

    @Test
    fun `historia zwraca osobne strony i sygnalizuje kolejne rekordy`() = runBlocking<Unit> {
        repeat(25) { index ->
            val timestamp = 1_000L + index
            repository.put(exercise("page-$index", createdAt = timestamp, result = result(timestamp)))
        }

        val firstPage = history.observePage(limit = 10, offset = 0, nameQuery = "").first()

        assertEquals(10, firstPage.entries.size)
        assertTrue(firstPage.hasMore)
        assertEquals("page-24", firstPage.entries.first().exerciseId)
        assertEquals("page-15", firstPage.entries.last().exerciseId)

        val secondPage = history.observePage(limit = 10, offset = 10, nameQuery = "").first()

        assertEquals(10, secondPage.entries.size)
        assertTrue(secondPage.hasMore)
        assertEquals("page-14", secondPage.entries.first().exerciseId)
        assertEquals("page-5", secondPage.entries.last().exerciseId)

        val thirdPage = history.observePage(limit = 10, offset = 20, nameQuery = "").first()
        assertEquals(5, thirdPage.entries.size)
        assertFalse(thirdPage.hasMore)
        assertEquals("page-4", thirdPage.entries.first().exerciseId)
        assertEquals("page-0", thirdPage.entries.last().exerciseId)
    }

    @Test
    fun `wynik bez wiersza w bazie nie wraca na liste, ale podsumowanie go pokazuje`() = runBlocking<Unit> {
        recent.put("ghost", result(1_000))
        assertTrue(history.observeAll().first().isEmpty())
        val entry = history.observe("ghost").first()
        assertNotNull(entry)
        assertEquals("Przysiad", entry!!.name)
    }

    @Test
    fun `dane z generatora dolaczaja do listy i sa oznaczone jako symulacja`() = runBlocking<Unit> {
        repository.put(exercise("real", createdAt = now, result = result(now)))
        generated.generate()
        val entries = history.observeAll().first()
        assertEquals("real", entries.first().exerciseId)
        assertTrue(entries.drop(1).all { it.isGenerated && it.isSimulated })
        assertTrue(entries.size > 10)
    }

    @Test
    fun `korekta treningu z generatora zostaje w pamieci, korekta prawdziwego idzie do bazy`() = runBlocking<Unit> {
        generated.generate()
        val generatedEntry = history.observeAll().first().first()
        val corrected = generatedEntry.result!!.copy(sets = generatedEntry.result!!.sets.map { it.copy(correctedReps = 3) })
        history.updateResult(generatedEntry.exerciseId, corrected)
        assertEquals(3, history.observe(generatedEntry.exerciseId).first()!!.result!!.sets.first().effectiveReps)
        assertTrue(repository.updatedIds.isEmpty())

        repository.put(exercise("real", createdAt = 1_000, result = result(1_000)))
        history.updateResult("real", result(1_000, reps = 6))
        assertEquals(listOf("real"), repository.updatedIds)
        assertEquals(6, history.observe("real").first()!!.result!!.sets.single().effectiveReps)
    }

    @Test
    fun `generator wylaczony w release nic nie dodaje`() = runBlocking<Unit> {
        val disabled = SimulatedHistoryStore(isEnabled = false)
        disabled.generate()
        assertTrue(disabled.observeAll().first().isEmpty())
    }

    @Test
    fun `generator jest powtarzalny, obejmuje 8 tygodni i nie siega dzisiaj`() {
        val first = SimulatedHistoryGenerator.generate(now, zone)
        val second = SimulatedHistoryGenerator.generate(now, zone)
        assertEquals(first, second)
        val today = LocalDate.of(2026, 10, 27)
        val days = first.map { java.time.Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zone).toLocalDate() }
        assertTrue(days.all { it.isBefore(today) && !it.isBefore(today.minusWeeks(8)) })
        assertEquals(3, first.map { it.templateId }.distinct().size)
        assertTrue(first.all { it.result!!.simulated && it.exerciseId.startsWith(SimulatedHistoryStore.ID_PREFIX) })
        // Symetria tylko w szablonie z symetrią i zawsze jako wynik testowy.
        val symmetrySets = first.flatMap { it.result!!.sets }.mapNotNull { it.symmetry }
        assertTrue(symmetrySets.isNotEmpty() && symmetrySets.all { it.isTestResult })
        // Progresja: ostatni przysiad cięższy niż pierwszy.
        val squats = first.filter { it.templateId == "sim-template-squat" }
        assertTrue(squats.last().result!!.sets.first().plannedWeightKg!! > squats.first().result!!.sets.first().plannedWeightKg!!)
        // Co najmniej jedna seria z wykryciem innym niż plan (do ostrzeżenia „sprawdź powtórzenia”).
        assertTrue(first.flatMap { it.result!!.sets }.any { it.detectedReps != null && it.detectedReps != it.plannedReps })
    }

    /** Atrapa repozytorium: przechowuje ćwiczenia i zapamiętuje, dla których wywołano updateResult. */
    private class MockExerciseRepository : IExerciseRepository {
        private val store = MutableStateFlow<Map<String, Exercise>>(emptyMap())
        val updatedIds = mutableListOf<String>()

        fun put(exercise: Exercise) = store.update { it + (exercise.id!! to exercise) }

        override suspend fun upsert(exercise: Exercise): String {
            put(exercise)
            return exercise.id!!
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
        override suspend fun updateResult(exerciseId: String, result: ExerciseResult) {
            updatedIds += exerciseId
            store.update { current -> current + (exerciseId to current.getValue(exerciseId).copy(result = result)) }
        }
        override suspend fun deleteById(id: String) = store.update { it - id }
    }
}
