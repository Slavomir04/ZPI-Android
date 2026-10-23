package com.example.zpi_android.ui.exercise

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ExerciseTemplateUiModel(
    val id: String,
    val name: String,
    val description: String,
)

data class ExerciseTemplatesUiState(
    val templates: List<ExerciseTemplateUiModel> = emptyList(),
    val selectedTemplateId: String? = null,
)

@HiltViewModel
class ExerciseTemplatesViewModel @Inject constructor() : ViewModel() {
    private val _uiState = MutableStateFlow(ExerciseTemplatesUiState())
    val uiState: StateFlow<ExerciseTemplatesUiState> = _uiState.asStateFlow()

    fun selectTemplate(id: String) {
        _uiState.update { state ->
            state.copy(selectedTemplateId = id.takeUnless { it == state.selectedTemplateId })
        }
    }

    fun updateTemplate(id: String, name: String, description: String) {
        _uiState.update { state ->
            state.copy(
                templates = state.templates.map { template ->
                    if (template.id == id) template.copy(name = name.trim(), description = description.trim()) else template
                },
            )
        }
    }

    fun deleteTemplate(id: String) {
        _uiState.update { state ->
            state.copy(
                templates = state.templates.filterNot { it.id == id },
                selectedTemplateId = state.selectedTemplateId.takeUnless { it == id },
            )
        }
    }
}
