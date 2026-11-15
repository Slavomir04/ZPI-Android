package com.example.zpi_android.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.exercise.ExerciseHistory
import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.data.exercise.HistoryEntriesPage
import com.example.zpi_android.data.exercise.SimulatedHistoryStore
import com.example.zpi_android.domain.exercise.ExerciseHistoryCounts
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

/** Stan ekranu Historii. */
data class HistoryUiState(
    /** Czy lista jest jeszcze wczytywana. */
    val isLoading: Boolean = true,
    /** Czy trwa dociąganie kolejnej partii. */
    val isLoadingMore: Boolean = false,
    /** Czy lokalna baza zawiera dalsze pasujące treningi. */
    val hasMore: Boolean = false,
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
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel @Inject constructor(
    private val history: ExerciseHistory,
    private val generator: SimulatedHistoryStore,
) : ViewModel() {

    private val query = MutableStateFlow("")
    /** Liczba stron pobranych do listy; każda strona ma stałe [PAGE_SIZE] rekordów. */
    private val requestedPageCount = MutableStateFlow(1)
    private val isLoadingMore = MutableStateFlow(false)
    private val errorMessage = MutableStateFlow<String?>(null)

    private val weekStartedAtEpochMs: Long = java.time.LocalDate.now(ZoneId.systemDefault())
        .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        .atStartOfDay(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

    /** `null` = jeszcze wczytujemy pierwszą partię. Zachowuje już pobrane strony w jednej liście UI. */
    private val page: Flow<HistoryEntriesPage?> = combine(requestedPageCount, query) { pageCount, query -> pageCount to query }
        .flatMapLatest { (pageCount, query) ->
            val pages = (0 until pageCount).map { pageIndex ->
                history.observePage(limit = PAGE_SIZE, offset = pageIndex * PAGE_SIZE, nameQuery = query)
            }
            combine<HistoryEntriesPage, HistoryEntriesPage>(*pages.toTypedArray()) { loadedPages: Array<HistoryEntriesPage> ->
                HistoryEntriesPage(
                    entries = loadedPages.flatMap { it.entries }
                        .distinctBy { it.exerciseId }
                        .sortedWith(compareByDescending<HistoryEntry> { it.startedAtEpochMs }.thenBy { it.exerciseId }),
                    hasMore = loadedPages.lastOrNull()?.hasMore == true,
                )
            }
        }
        .map<HistoryEntriesPage, HistoryEntriesPage?> { it }
        .onEach { isLoadingMore.value = false }
        .catch { error ->
            isLoadingMore.value = false
            errorMessage.value = "Nie udało się wczytać historii (${error.message})"
            emit(HistoryEntriesPage(emptyList(), hasMore = false))
        }
        .onStart { emit(null) }

    private val counts: Flow<ExerciseHistoryCounts?> = history.observeCounts(weekStartedAtEpochMs)
        .map<ExerciseHistoryCounts, ExerciseHistoryCounts?> { it }
        .onStart { emit(null) }
        .catch { error ->
            errorMessage.value = "Nie udało się wczytać historii (${error.message})"
            emit(ExerciseHistoryCounts(total = 0, thisWeek = 0))
        }

    private data class PageSources(
        val page: HistoryEntriesPage?,
        val counts: ExerciseHistoryCounts?,
        val isLoadingMore: Boolean,
    )

    /** Stan ekranu Historii. */
    val uiState: StateFlow<HistoryUiState> =
        combine(
            combine(page, counts, isLoadingMore, ::PageSources),
            query,
            generator.observeHasData(),
            errorMessage,
        ) { sources, query, hasGenerated, error ->
            val entries = sources.page?.entries.orEmpty()
            val counts = sources.counts ?: ExerciseHistoryCounts(total = 0, thisWeek = 0)
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            HistoryUiState(
                isLoading = sources.page == null || sources.counts == null,
                isLoadingMore = sources.isLoadingMore,
                hasMore = sources.page?.hasMore == true,
                days = entries.groupByDay(now, zone),
                totalCount = counts.total,
                thisWeekCount = counts.thisWeek,
                query = query,
                generatorAvailable = generator.isEnabled,
                hasGeneratedData = hasGenerated,
                errorMessage = error,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState(generatorAvailable = generator.isEnabled))

    /** Ustawia frazę wyszukiwania [value]. */
    fun onQueryChange(value: String) {
        query.value = value
        requestedPageCount.value = 1
        isLoadingMore.value = false
    }

    /** Dociąga następną stronę po [PAGE_SIZE] rekordów, bez rozszerzania wcześniejszego zapytania SQL. */
    fun loadNextPage() {
        val current = uiState.value
        if (current.isLoading || current.isLoadingMore || !current.hasMore) return
        isLoadingMore.value = true
        requestedPageCount.value += 1
    }

    /** Generuje przykładowe treningi (tylko build deweloperski). */
    fun generateTestData() = generator.generate()

    /** Usuwa wygenerowane treningi. */
    fun clearTestData() = generator.clear()

    /** Zamyka komunikat błędu. */
    fun dismissError() {
        errorMessage.value = null
    }

    private companion object {
        const val PAGE_SIZE = 10
    }
}
