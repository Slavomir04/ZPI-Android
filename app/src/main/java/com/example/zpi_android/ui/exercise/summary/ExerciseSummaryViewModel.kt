package com.example.zpi_android.ui.exercise.summary

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.exercise.ExerciseHistory
import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTotals
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.totals
import com.example.zpi_android.domain.exercise.withSet
import com.example.zpi_android.ui.common.NavArgs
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

/** Stan podsumowania ćwiczenia i szczegółów serii. */
data class ExerciseSummaryUiState(
    /** Czy dane są jeszcze wczytywane. */
    val isLoading: Boolean = true,
    /** Czy ćwiczenia nie znaleziono. */
    val notFound: Boolean = false,
    /** Identyfikator ćwiczenia. */
    val exerciseId: String = "",
    /** Nazwa ćwiczenia. */
    val name: String = "",
    /** Początek ćwiczenia (ms od epoki Unix); `null` przed wczytaniem. */
    val startedAtEpochMs: Long? = null,
    /** Status ćwiczenia; `null` dla treningu spoza bazy (generator danych testowych). */
    val status: Exercise.Status? = null,
    /** `null` = ćwiczenie bez zapisanego wyniku. */
    val result: ExerciseResult? = null,
    /** Agregaty ćwiczenia z uwzględnieniem korekt; `null` bez wyniku. */
    val totals: ExerciseTotals? = null,
    /** Seria wybrana na ekranie szczegółów serii (`null` na ekranie podsumowania ćwiczenia). */
    val selectedSetNumber: Int? = null,
    /** Dane testowe (generator albo symulowane moduły) – ekran pokazuje oznaczenie „SYMULACJA”. */
    val isSimulated: Boolean = false,
    /** Szablon został usunięty – trening zostaje w historii. */
    val templateDeleted: Boolean = false,
    /** Komunikat do pokazania (np. błąd zapisu korekty) albo `null`. */
    val message: String? = null,
    /** Wykresy serii z DATA; `null` = jeszcze nie wczytane albo starsze ćwiczenie (wykresy z wyniku). */
    val charts: ExerciseCharts? = null,
) {
    /** Wybrana seria albo `null` na ekranie podsumowania ćwiczenia. */
    val selectedSet: SetRecord? get() = selectedSetNumber?.let { number -> result?.sets?.firstOrNull { it.setNumber == number } }
}

/**
 * Podsumowanie wykonanego ćwiczenia – wspólne dla ekranu po treningu, Historii i Startu.
 * Ten sam ViewModel obsługuje szczegóły wybranej serii (argument [NavArgs.SET_NUMBER]) i jej korektę.
 *
 * Źródło danych: [ExerciseHistory] – łączy bazę, wyniki z bieżącego uruchomienia i (w buildzie deweloperskim)
 * treningi z generatora danych testowych. Korekta idzie tam, skąd pochodzi trening.
 */
@HiltViewModel
class ExerciseSummaryViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val history: ExerciseHistory,
) : ViewModel() {

    private val exerciseId: String = requireNotNull(savedStateHandle[NavArgs.EXERCISE_ID]) { "Brak id ćwiczenia" }
    private val setNumber: Int? = savedStateHandle.get<Any?>(NavArgs.SET_NUMBER)?.toString()?.toIntOrNull()

    private val message = MutableStateFlow<String?>(null)

    /** `null` = ćwiczenie niedostępne (albo błąd odczytu – wtedy komunikat). */
    private val entry: Flow<HistoryEntry?> = history.observe(exerciseId)
        .catch { error ->
            message.value = "Nie udało się wczytać ćwiczenia (${error.message})"
            emit(null)
        }

    /** Wykresy z DATA. Błąd odczytu nie blokuje podsumowania – zostają wykresy z wyniku (starsze ćwiczenia). */
    private val charts: Flow<ExerciseCharts?> = history.observeCharts(exerciseId).catch { emit(null) }

    /** Stan podsumowania. */
    val uiState: StateFlow<ExerciseSummaryUiState> =
        combine(entry, message, charts) { entry, message, charts ->
            val result = entry?.result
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
                templateDeleted = entry?.templateDeleted == true,
                message = message,
                charts = charts,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseSummaryUiState(exerciseId = exerciseId, selectedSetNumber = setNumber))

    /** Ręczna korekta serii po treningu: `null` = brak korekty. Zapisuje tylko wynik (bez przepisywania próbek). */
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

    /** Zamyka komunikat. */
    fun dismissMessage() {
        message.value = null
    }

    private companion object {
        const val MAX_REPS = 999
        const val MAX_WEIGHT_KG = 999.0
    }
}
