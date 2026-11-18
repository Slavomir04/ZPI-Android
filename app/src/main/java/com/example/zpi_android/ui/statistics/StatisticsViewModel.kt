package com.example.zpi_android.ui.statistics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.ui.history.ExerciseHistory
import com.example.zpi_android.ui.history.HistoryEntry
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

data class StatisticsUiState(
    val isLoading: Boolean = true,
    val range: StatsRange = StatsRange.DAYS_30,
    val overview: StatsOverview? = null,
    val templates: List<TemplateOption> = emptyList(),
    val selectedTemplateId: String? = null,
    val progress: TemplateProgress? = null,
    // Odróżnia „brak treningów” od „brak treningów w tym zakresie”.
    val hasAnyTraining: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class StatisticsViewModel @Inject constructor(history: ExerciseHistory) : ViewModel() {

    private val range = MutableStateFlow(StatsRange.DAYS_30)
    // null = ostatnio trenowany szablon.
    private val selectedTemplateId = MutableStateFlow<String?>(null)
    private val errorMessage = MutableStateFlow<String?>(null)

    private val entries: Flow<List<HistoryEntry>?> = history.observeAll()
        .map<List<HistoryEntry>, List<HistoryEntry>?> { it }
        .onStart { emit(null) }
        .catch { error ->
            errorMessage.value = "Nie udało się wczytać historii (${error.message})"
            emit(emptyList())
        }

    val uiState: StateFlow<StatisticsUiState> =
        combine(entries, range, selectedTemplateId, errorMessage) { entries, range, selected, error ->
            if (entries == null) return@combine StatisticsUiState(isLoading = true, range = range, errorMessage = error)
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val inRange = StatisticsCalculator.inRange(entries, range, now, zone)
            val templates = StatisticsCalculator.templateOptions(inRange)
            val templateId = selected?.takeIf { id -> templates.any { it.templateId == id } } ?: templates.firstOrNull()?.templateId
            StatisticsUiState(
                isLoading = false,
                range = range,
                overview = inRange.takeIf { it.isNotEmpty() }?.let { StatisticsCalculator.overview(it, range, now, zone) },
                templates = templates,
                selectedTemplateId = templateId,
                progress = templateId?.let { StatisticsCalculator.progress(inRange, it) },
                hasAnyTraining = entries.any { !it.result?.sets.isNullOrEmpty() },
                errorMessage = error,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatisticsUiState())

    fun selectRange(value: StatsRange) {
        range.value = value
    }

    fun selectTemplate(templateId: String) {
        selectedTemplateId.value = templateId
    }

    fun dismissError() {
        errorMessage.value = null
    }
}
