package com.example.zpi_android.ui.exercise

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.trainingPlan
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Szablon przygotowany do wyświetlenia na liście. */
data class TemplateListItem(
    /** Szablon z repozytorium. */
    val template: ExerciseTemplate,
    /** Plan treningu odczytany z sekwencji szablonu. */
    val plan: TrainingPlan,
    /** `false` = szablon udostępniony (userId == null) lub cudzy – można go tylko skopiować. */
    val isOwned: Boolean,
    /** `null` = jeszcze nie uruchamiany. */
    val usage: TemplateUsage? = null,
) {
    /** Czy przed ćwiczeniem trzeba przejść przez przygotowanie (dwa moduły + montaż + strony). */
    val requiresSetup: Boolean get() = plan.settings.symmetryTracking
}

data class ExerciseTemplatesUiState(
    /** Czy lista jest jeszcze wczytywana. */
    val isLoading: Boolean = true,
    /** Szablony po filtrowaniu i w docelowej kolejności. */
    val items: List<TemplateListItem> = emptyList(),
    /** Ile szablonów jest w ogóle (żeby odróżnić „brak szablonów” od „brak wyników wyszukiwania”). */
    val totalCount: Int = 0,
    /** Bieżąca fraza wyszukiwania. */
    val query: String = "",
    /** Czy użytkownik jest zalogowany. */
    val isSignedIn: Boolean = false,
    /** Komunikat błędu do pokazania albo `null`. */
    val errorMessage: String? = null,
)

/**
 * Lista szablonów: wyszukiwanie po nazwie (na bieżąco) i kolejność według ostatniego uruchomienia.
 * Datę ostatniego uruchomienia bierze z lekkiej historii ćwiczeń ([IExerciseRepository.observeHistoryItems]).
 */
@HiltViewModel
class ExerciseTemplatesViewModel @Inject constructor(
    private val templateRepository: IExerciseTemplateRepository,
    exerciseRepository: IExerciseRepository,
    authRepository: IAuthRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val errorMessage = MutableStateFlow<String?>(null)

    /** `null` = jeszcze wczytujemy. Repozytorium samo śledzi zalogowanego użytkownika i zmiany w bazie. */
    private val templates: Flow<List<ExerciseTemplate>?> = templateRepository.observeAvailable()
        .map<List<ExerciseTemplate>, List<ExerciseTemplate>?> { it }
        .onStart { emit(null) }
        .catch { error ->
            errorMessage.value = "Nie udało się wczytać szablonów (${error.message})"
            emit(emptyList())
        }

    /** Historia jest tylko do sortowania – jeśli się nie wczyta, lista i tak działa (kolejność wg daty utworzenia). */
    private val usage: Flow<Map<String, TemplateUsage>> = exerciseRepository.observeHistoryItems()
        .map(::historyTemplateUsage)
        .onStart { emit(emptyMap()) }
        .catch { emit(emptyMap()) }

    /** Stan listy szablonów. */
    val uiState: StateFlow<ExerciseTemplatesUiState> =
        combine(templates, usage, authRepository.user, query, errorMessage) { templates, usage, user, query, error ->
            val all = templates.orEmpty().map { template ->
                TemplateListItem(
                    template = template,
                    plan = template.trainingPlan(),
                    isOwned = user != null && template.userId == user.id,
                    usage = usage[template.id],
                )
            }
            ExerciseTemplatesUiState(
                isLoading = templates == null,
                items = orderTemplates(all, query),
                totalCount = all.size,
                query = query,
                isSignedIn = user != null,
                errorMessage = error,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ExerciseTemplatesUiState(),
        )

    /** Ustawia frazę wyszukiwania [value]; lista filtruje się na bieżąco. */
    fun onQueryChange(value: String) {
        query.value = value.take(MAX_QUERY_LENGTH)
    }

    fun deleteTemplate(id: String) {
        viewModelScope.launch {
            try {
                templateRepository.deleteById(id)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                errorMessage.value = "Nie udało się usunąć szablonu (${error.message})"
            }
        }
    }

    /** Zamyka komunikat błędu. */
    fun dismissError() {
        errorMessage.value = null
    }

    private companion object {
        const val MAX_QUERY_LENGTH = 60
    }
}
