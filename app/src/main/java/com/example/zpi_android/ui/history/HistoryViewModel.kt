package com.example.zpi_android.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.exercise.ExerciseHistory
import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.data.exercise.SimulatedHistoryStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/** Stan ekranu Historii. */
data class HistoryUiState(
    /** Czy lista jest jeszcze wczytywana. */
    val isLoading: Boolean = true,
    /** Dni po wyszukaniu, od najnowszego. */
    val days: List<HistoryDay> = emptyList(),
    /** Wszystkie widoczne treningi (bez wyszukiwania) – do kafelków i do odróżnienia „pusto” od „brak wyników”. */
    val totalCount: Int = 0,
    /** Liczba treningów w bieżącym tygodniu. */
    val thisWeekCount: Int = 0,
    /** Bieżąca fraza wyszukiwania. */
    val query: String = "",
    /** Build deweloperski: można wygenerować/usunąć dane testowe. */
    val generatorAvailable: Boolean = false,
    /** Czy są wygenerowane dane testowe (przycisk „Usuń” zamiast „Wygeneruj”). */
    val hasGeneratedData: Boolean = false,
    /** Komunikat błędu do pokazania albo `null`. */
    val errorMessage: String? = null,
)

/**
 * Historia treningów: lista z wyszukiwaniem, pogrupowana po dniach. Dotknięcie wiersza otwiera
 * to samo podsumowanie co po treningu (z korektą serii).
 */
@HiltViewModel
class HistoryViewModel @Inject constructor(
    history: ExerciseHistory,
    private val generator: SimulatedHistoryStore,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val errorMessage = MutableStateFlow<String?>(null)

    /** `null` = jeszcze wczytujemy. */
    private val entries: Flow<List<HistoryEntry>?> = history.observeAll()
        .map<List<HistoryEntry>, List<HistoryEntry>?> { list -> list.filter { it.isVisibleInHistory() } }
        .onStart { emit(null) }
        .catch { error ->
            errorMessage.value = "Nie udało się wczytać historii (${error.message})"
            emit(emptyList())
        }

    /** Stan ekranu Historii. */
    val uiState: StateFlow<HistoryUiState> =
        combine(entries, query, generator.observeHasData(), errorMessage) { entries, query, hasGenerated, error ->
            val all = entries.orEmpty()
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            HistoryUiState(
                isLoading = entries == null,
                days = all.matching(query).groupByDay(now, zone),
                totalCount = all.size,
                thisWeekCount = all.countThisWeek(now, zone),
                query = query,
                generatorAvailable = generator.isEnabled,
                hasGeneratedData = hasGenerated,
                errorMessage = error,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState(generatorAvailable = generator.isEnabled))

    /** Ustawia frazę wyszukiwania [value]. */
    fun onQueryChange(value: String) {
        query.value = value
    }

    /** Generuje przykładowe treningi (tylko build deweloperski). */
    fun generateTestData() = generator.generate()

    /** Usuwa wygenerowane treningi. */
    fun clearTestData() = generator.clear()

    /** Zamyka komunikat błędu. */
    fun dismissError() {
        errorMessage.value = null
    }
}
