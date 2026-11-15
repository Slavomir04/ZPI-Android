package com.example.zpi_android.exercise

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
import com.example.zpi_android.domain.exercise.ExerciseTemplateFilter
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.withSet
import com.example.zpi_android.domain.pagination.Page
import java.util.UUID
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Miękkie usuwanie szablonów – kontrakt z KDoc [IExerciseTemplateRepository.deleteById] i [IExerciseRepository].
 *
 * Repozytoria to atrapy w pamięci realizujące ten kontrakt: `deleteById` =
 * `UPDATE EXERCISE_TEMPLATE SET deleted_at = ?, updated_at = ?` (bez kasowania ćwiczeń),
 * a zapytania o ćwiczenia nie filtrują po `template.deleted_at IS NULL`.
 */
@OptIn(ExperimentalTime::class)
class TemplateSoftDeleteTest {

    private val repositories = InMemoryRepositories()
    private val templates = repositories.templateRepository
    private val exercises = repositories.exerciseRepository

    private val template = ExerciseTemplate(
        id = "t1",
        userId = "me",
        name = "Wyciskanie",
        sequenceJson = TrainingPlan(listOf(SetStep())).toSequence(),
        createdAt = Instant.fromEpochMilliseconds(0),
    )
    private val charts = ExerciseCharts(sets = listOf(SetCharts(setNumber = 1, velocity = ChartData(timesMs = listOf(0, 120), series = listOf(ChartValues(ChartKeys.VELOCITY, listOf(0f, 0.8f)))))))
    private val result = ExerciseResult(
        template = TemplateSnapshot("t1", "Wyciskanie", TrackingSettingsStep(), listOf(SetStep(8, 60.0))),
        startedAtEpochMs = 0,
        finishedAtEpochMs = 60_000,
        sets = listOf(SetRecord(setNumber = 1, plannedReps = 8, plannedWeightKg = 60.0, detectedReps = 8, startedAtEpochMs = 0, durationMs = 40_000)),
    )

    private suspend fun trainAndDelete(): String {
        templates.upsert(template)
        val exerciseId = exercises.upsert(
            Exercise(name = "Wyciskanie", exerciseTemplate = template, data = ExerciseData(charts), result = result,
                status = Exercise.Status.FINISHED, createdAt = Instant.fromEpochMilliseconds(0)),
        )
        repositories.now = Instant.fromEpochMilliseconds(5_000)
        templates.deleteById(template.id)
        return exerciseId
    }

    @Test
    fun `usuniety szablon znika z listy i nie da sie go pobrac ani edytowac`() = runBlocking<Unit> {
        trainAndDelete()
        assertTrue(templates.getAvailable().isEmpty())
        assertTrue(templates.observeAvailable().first().isEmpty())
        assertNull(templates.getById(template.id))
        assertNull(templates.observeById(template.id).first())
        assertThrows(IllegalArgumentException::class.java) { runBlocking { templates.upsert(template.copy(name = "Nowa nazwa")) } }
    }

    @Test
    fun `historia zostaje - wynik i wykresy, szablon oznaczony jako usuniety`() = runBlocking<Unit> {
        val exerciseId = trainAndDelete()
        val history = exercises.observeHistoryItems().first()
        assertEquals(1, history.size)
        assertEquals(result, history.single().result)
        assertTrue(history.single().templateDeleted)

        val details = exercises.getById(exerciseId)!!
        assertEquals(charts, details.data!!.charts)
        assertNotNull(details.exerciseTemplate.deletedAt)
        assertNotNull(exercises.observeById(exerciseId).first())
    }

    @Test
    fun `nowy trening na usunietym szablonie jest odrzucany, korekta starego dziala`() = runBlocking<Unit> {
        val exerciseId = trainAndDelete()
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { exercises.upsert(Exercise(name = "Wyciskanie", exerciseTemplate = template, status = Exercise.Status.CREATED)) }
        }
        exercises.updateResult(exerciseId, result.withSet(result.sets.single().copy(correctedReps = 7)))
        assertEquals(7, exercises.getById(exerciseId)!!.result!!.sets.single().effectiveReps)
        exercises.deleteById(exerciseId)
        assertTrue(exercises.getAll().isEmpty())
    }

    @Test
    fun `ponowne usuniecie albo usuniecie nieistniejacego szablonu to blad`() = runBlocking<Unit> {
        trainAndDelete()
        assertThrows(IllegalArgumentException::class.java) { runBlocking { templates.deleteById(template.id) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { templates.deleteById("brak") } }
    }

    /**
     * Para atrap ze wspólnym magazynem – jak dwie tabele w jednej bazie.
     * Ćwiczenie zawsze dostaje bieżący stan swojego szablonu (odpowiednik JOIN-a), także usuniętego.
     */
    private class InMemoryRepositories {
        private val templateRows = MutableStateFlow<Map<String, ExerciseTemplate>>(emptyMap())
        private val exerciseRows = MutableStateFlow<Map<String, Exercise>>(emptyMap())
        var now: Instant = Instant.fromEpochMilliseconds(1_000)

        private fun Map<String, ExerciseTemplate>.active(id: String) = this[id]?.takeIf { it.deletedAt == null }
        private fun Exercise.joined(rows: Map<String, ExerciseTemplate>) = copy(exerciseTemplate = rows[exerciseTemplate.id] ?: exerciseTemplate)

        val templateRepository = object : IExerciseTemplateRepository {
            override suspend fun upsert(entity: ExerciseTemplate) {
                require(entity.createdAt <= entity.updatedAt)
                require(templateRows.value[entity.id]?.deletedAt == null) { "Exercise template has been deleted" }
                templateRows.update { it + (entity.id to entity) }
            }
            override suspend fun getById(id: String) = templateRows.value.active(id)
            override suspend fun getAvailable() = templateRows.value.values.filter { it.deletedAt == null }
            override suspend fun search(filter: ExerciseTemplateFilter, limit: Int, offset: Int) =
                getAvailable().let { Page(it.drop(offset).take(limit), limit, offset, it.size.toLong()) }
            override fun observeById(id: String): Flow<ExerciseTemplate?> = templateRows.map { it.active(id) }
            override fun observeAvailable(): Flow<List<ExerciseTemplate>> = templateRows.map { rows -> rows.values.filter { it.deletedAt == null } }
            override fun observeSearch(filter: ExerciseTemplateFilter, limit: Int, offset: Int) =
                observeAvailable().map { templates ->
                    Page(templates.drop(offset).take(limit), limit, offset, templates.size.toLong())
                }
            override suspend fun deleteById(id: String) {
                val existing = requireNotNull(templateRows.value.active(id)) { "Exercise template does not exist" }
                templateRows.update { it + (id to existing.copy(deletedAt = now, updatedAt = now)) }
            }
        }

        val exerciseRepository = object : IExerciseRepository {
            override suspend fun upsert(exercise: Exercise): String {
                require(exercise.createdAt <= exercise.updatedAt)
                val storedTemplate = requireNotNull(templateRows.value[exercise.exerciseTemplate.id]) { "Exercise template does not exist" }
                val isNew = exercise.id == null || exercise.id !in exerciseRows.value
                require(!isNew || storedTemplate.deletedAt == null) { "Cannot start an exercise from a deleted template" }
                val id = exercise.id ?: UUID.randomUUID().toString()
                exerciseRows.update { it + (id to exercise.copy(id = id)) }
                return id
            }
            override suspend fun getById(id: String) = exerciseRows.value[id]?.joined(templateRows.value)
            override suspend fun getAll() = exerciseRows.value.values.map { it.joined(templateRows.value) }
            override suspend fun search(filter: ExerciseFilter, limit: Int, offset: Int) =
                getAll().let { Page(it.drop(offset).take(limit), limit, offset, it.size.toLong()) }
            override fun observeById(id: String): Flow<Exercise?> = combine(exerciseRows, templateRows) { rows, t -> rows[id]?.joined(t) }
            override fun observeAll(): Flow<List<Exercise>> = combine(exerciseRows, templateRows) { rows, t -> rows.values.map { it.joined(t) } }
            override fun observeSearch(filter: ExerciseFilter, limit: Int, offset: Int) =
                observeAll().map { exercises ->
                    Page(exercises.drop(offset).take(limit), limit, offset, exercises.size.toLong())
                }
            override suspend fun deleteById(id: String) {
                require(id in exerciseRows.value) { "Exercise does not exist" }
                exerciseRows.update { it - id }
            }
        }
    }
}
