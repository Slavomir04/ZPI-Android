package com.example.zpi_android.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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

data class HistoryUiState(
    val isLoading: Boolean = true,
    /** Czy trwa dociąganie kolejnej partii. */
    val isLoadingMore: Boolean = false,
    /** Czy lokalna baza zawiera dalsze pasujące treningi. */
    val hasMore: Boolean = false,
    val days: List<HistoryDay> = emptyList(),
    val totalCount: Int = 0,
    val thisWeekCount: Int = 0,
    val query: String = "",
    val errorMessage: String? = null,
)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel @Inject constructor(
    private val history: ExerciseHistory,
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

    val uiState: StateFlow<HistoryUiState> =
        combine(
            combine(page, counts, isLoadingMore, ::PageSources),
            query,
            errorMessage,
        ) { sources, query, error ->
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
                errorMessage = error,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())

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

    fun dismissError() {
        errorMessage.value = null
    }

    private companion object {
        const val PAGE_SIZE = 10
    }
}
