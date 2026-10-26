package com.example.zpi_android.ui.exercise

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.exercise.ExerciseTemplate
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Szablon przygotowany do wyświetlenia na liście. */
data class TemplateListItem(
    val template: ExerciseTemplate,
    val plan: TrainingPlan,
    /** `false` = szablon udostępniony (userId == null) lub cudzy – można go tylko skopiować. */
    val isOwned: Boolean,
)

data class ExerciseTemplatesUiState(
    val isLoading: Boolean = true,
    val items: List<TemplateListItem> = emptyList(),
    val selectedTemplateId: String? = null,
    val isSignedIn: Boolean = false,
    val errorMessage: String? = null,
) {
    val selectedItem: TemplateListItem? get() = items.firstOrNull { it.template.id == selectedTemplateId }
}

@HiltViewModel
class ExerciseTemplatesViewModel @Inject constructor(
    private val templateRepository: IExerciseTemplateRepository,
    authRepository: IAuthRepository,
) : ViewModel() {

    private val selectedTemplateId = MutableStateFlow<String?>(null)
    private val errorMessage = MutableStateFlow<String?>(null)

    /** `null` = jeszcze wczytujemy. Repozytorium samo śledzi zalogowanego użytkownika i zmiany w bazie. */
    private val templates: Flow<List<ExerciseTemplate>?> = templateRepository.observeAvailable()
        .map<List<ExerciseTemplate>, List<ExerciseTemplate>?> { it }
        .onStart { emit(null) }
        .catch { error ->
            errorMessage.value = "Nie udało się wczytać szablonów (${error.message})"
            emit(emptyList())
        }

    val uiState: StateFlow<ExerciseTemplatesUiState> =
        combine(templates, authRepository.user, selectedTemplateId, errorMessage) { templates, user, selectedId, error ->
            val items = templates.orEmpty().map { template ->
                TemplateListItem(
                    template = template,
                    plan = template.trainingPlan(),
                    isOwned = user != null && template.userId == user.id,
                )
            }
            ExerciseTemplatesUiState(
                isLoading = templates == null,
                items = items,
                // Jeśli zaznaczony szablon zniknął (usunięty), zaznaczenie znika samo.
                selectedTemplateId = selectedId?.takeIf { id -> items.any { it.template.id == id } },
                isSignedIn = user != null,
                errorMessage = error,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ExerciseTemplatesUiState(),
        )

    /** Kliknięcie zaznaczonego szablonu odznacza go. */
    fun selectTemplate(id: String) {
        selectedTemplateId.update { current -> if (current == id) null else id }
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

    fun dismissError() {
        errorMessage.value = null
    }
}
