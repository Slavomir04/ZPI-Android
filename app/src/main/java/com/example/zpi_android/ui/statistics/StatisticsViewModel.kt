package com.example.zpi_android.ui.statistics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.exercise.ExerciseHistory
import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.data.exercise.isVisibleInHistory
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

/** Stan ekranu Statystyk. */
data class StatisticsUiState(
    /** Czy dane są jeszcze wczytywane. */
    val isLoading: Boolean = true,
    /** Wybrany zakres czasu. */
    val range: StatsRange = StatsRange.DAYS_30,
    /** `null` = brak treningów w zakresie. */
    val overview: StatsOverview? = null,
    /** Szablony trenowane w zakresie, od ostatnio trenowanego. */
    val templates: List<TemplateOption> = emptyList(),
    /** Wybrany szablon w „Postępie” (domyślnie ostatnio trenowany); `null`, gdy w zakresie nie ma treningów. */
    val selectedTemplateId: String? = null,
    /** Postęp wybranego szablonu; `null`, gdy w zakresie nie ma treningów. */
    val progress: TemplateProgress? = null,
    /** Czy w ogóle są jakieś treningi (żeby odróżnić „pusto” od „pusto w tym zakresie”). */
    val hasAnyTraining: Boolean = false,
    /** Komunikat błędu do pokazania albo `null`. */
    val errorMessage: String? = null,
)

/**
 * Statystyki: przegląd zakresu (treningi i podniesiony ciężar w tygodniach) oraz postęp wybranego szablonu.
 * Wszystko liczy [StatisticsCalculator] z tej samej historii co ekran Historia.
 */
@HiltViewModel
class StatisticsViewModel @Inject constructor(history: ExerciseHistory) : ViewModel() {

    private val range = MutableStateFlow(StatsRange.DAYS_30)
    /** `null` = wybierz automatycznie ostatnio trenowany szablon. */
    private val selectedTemplateId = MutableStateFlow<String?>(null)
    private val errorMessage = MutableStateFlow<String?>(null)

    private val entries: Flow<List<HistoryEntry>?> = history.observeAll()
        .map<List<HistoryEntry>, List<HistoryEntry>?> { list -> list.filter { it.isVisibleInHistory() } }
        .onStart { emit(null) }
        .catch { error ->
            errorMessage.value = "Nie udało się wczytać historii (${error.message})"
            emit(emptyList())
        }

    /** Stan ekranu Statystyk. */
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

    /** Zmienia zakres czasu na [value]. */
    fun selectRange(value: StatsRange) {
        range.value = value
    }

    /** Wybiera szablon [templateId] w „Postępie”. */
    fun selectTemplate(templateId: String) {
        selectedTemplateId.value = templateId
    }

    /** Zamyka komunikat błędu. */
    fun dismissError() {
        errorMessage.value = null
    }
}
