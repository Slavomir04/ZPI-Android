package com.example.zpi_android.ui.history

import com.example.zpi_android.domain.common.FilterExpression
import com.example.zpi_android.domain.common.Page
import com.example.zpi_android.domain.common.PageRequest
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.ui.testing.*
import io.mockk.coVerify
import io.mockk.every
import io.mockk.slot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ExerciseHistoryTest {
    private val fixtures = FrontendFixtures()
    private val history = ExerciseHistory(fixtures.exerciseRepository)

    @Test fun escapesSearchWildcardsAndPreservesPageRequest() = runTest {
        val filter = slot<ExerciseFilter>()
        every { fixtures.exerciseRepository.observeSearch(capture(filter), PageRequest(10, 20)) } returns flowOf(Page(emptyList(), 10, 20, 0))
        history.observePage(10, 20, "  50%_\\  ").first()
        val conditions = (filter.captured.where as FilterExpression.And).terms
        assertTrue(conditions.contains(ExerciseFilter.NameLike("%50\\%\\_\\\\%")))
        assertTrue(conditions.contains(ExerciseFilter.CountedSets(min = 1)))
    }

    @Test fun countsUseRepositoryTotalsRatherThanPageSizes() = runTest {
        var call = 0
        every { fixtures.exerciseRepository.observeSearch(any(), PageRequest(1)) } answers {
            flowOf(Page(emptyList(), 1, 0, if (call++ == 0) 47 else 8))
        }
        assertEquals(ExerciseHistoryCounts(47, 8), history.observeCounts(0).first())
    }

    @Test fun observesOnlyRecordedExercisesAndDelegatesCorrections() = runTest {
        val recorded = testExercise()
        fixtures.exercises.value = listOf(recorded, testExercise("empty").copy(countedSets = 0))
        assertEquals(listOf(recorded), history.observeAll().first())
        fixtures.entry.value = recorded
        assertEquals(recorded, history.observe("exercise").first())
        history.updateResult("exercise", recorded.result!!)
        coVerify(exactly = 1) { fixtures.exerciseRepository.updateResult("exercise", recorded.result) }
    }
}
