package com.example.zpi_android.ui.exercise.summary

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.IExerciseDataRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.ExerciseTotals
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.totals
import com.example.zpi_android.domain.exercise.withSet
import com.example.zpi_android.ui.common.NavArgs
import com.example.zpi_android.ui.history.ExerciseHistory
import com.example.zpi_android.ui.history.isSimulated
import com.example.zpi_android.ui.history.startedAtEpochMs
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ExerciseSummaryUiState(
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val exerciseId: String = "",
    val name: String = "",
    val startedAtEpochMs: Long? = null,
    val status: Exercise.Status? = null,
    val result: ExerciseResult? = null,
    val totals: ExerciseTotals? = null,
    val selectedSetNumber: Int? = null,
    val isSimulated: Boolean = false,
    val templateDeleted: Boolean = false,
    val charts: ExerciseCharts? = null,
    val message: String? = null,
) {
    val selectedSet: SetRecord? get() = selectedSetNumber?.let { number -> result?.sets?.firstOrNull { it.setNumber == number } }
}

// Wspólny dla podsumowania ćwiczenia i szczegółów serii (seria wybierana argumentem nawigacji).
@HiltViewModel
class ExerciseSummaryViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val history: ExerciseHistory,
    private val templateRepository: IExerciseTemplateRepository,
    private val exerciseData: IExerciseDataRepository,
) : ViewModel() {

    private val exerciseId: String = requireNotNull(savedStateHandle[NavArgs.EXERCISE_ID]) { "Brak id ćwiczenia" }
    private val setNumber: Int? = savedStateHandle.get<Any?>(NavArgs.SET_NUMBER)?.toString()?.toIntOrNull()

    private val message = MutableStateFlow<String?>(null)

    private val entry: Flow<Exercise?> = history.observe(exerciseId)
        .catch { error ->
            message.value = "Nie udało się wczytać ćwiczenia (${error.message})"
            emit(null)
        }

    val uiState: StateFlow<ExerciseSummaryUiState> =
        combine(entry, message) { entry, message ->
            val result = entry?.result
            val template = entry?.let { templateRepository.getById(it.templateId) }
            val charts = if (setNumber == null) null else entry?.id?.let { loadCharts(it) }
            ExerciseSummaryUiState(
                isLoading = false,
                notFound = entry == null,
                exerciseId = exerciseId,
                name = entry?.name.orEmpty(),
                startedAtEpochMs = entry?.startedAtEpochMs,
                status = entry?.status,
                result = result,
                totals = result?.totals(),
                selectedSetNumber = setNumber,
                isSimulated = entry?.isSimulated == true,
                templateDeleted = entry != null && template == null,
                charts = charts,
                message = message,
            )
        }.catch { error ->
            emit(ExerciseSummaryUiState(isLoading = false, exerciseId = exerciseId,
                message = "Nie udało się wczytać ćwiczenia (${error.message})"))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseSummaryUiState(exerciseId = exerciseId, selectedSetNumber = setNumber))

    fun correctSet(setNumber: Int, reps: Int?, weightKg: Double?) {
        val current = uiState.value.result ?: return
        val set = current.sets.firstOrNull { it.setNumber == setNumber } ?: return
        if ((reps != null && reps !in 0..MAX_REPS) || (weightKg != null && weightKg !in 0.0..MAX_WEIGHT_KG)) {
            message.value = "Popraw wartości: powtórzenia 0–$MAX_REPS, ciężar 0–${MAX_WEIGHT_KG.toInt()} kg."
            return
        }
        val updated = current.withSet(set.copy(correctedReps = reps, correctedWeightKg = weightKg))
        viewModelScope.launch {
            try {
                history.updateResult(exerciseId, updated)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                message.value = "Nie udało się zapisać korekty (${error.message})"
            }
        }
    }

    private suspend fun loadCharts(exerciseId: String): ExerciseCharts? = try {
        exerciseData.getByExerciseId(exerciseId)?.charts
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        null
    }

    fun dismissMessage() {
        message.value = null
    }

    private companion object {
        const val MAX_REPS = 999
        const val MAX_WEIGHT_KG = 999.0
    }
}
