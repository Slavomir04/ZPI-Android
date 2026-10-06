package com.example.zpi_android.ui.exercise

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class SquatUiStatus {
    START,
    IN_PROGRESS,
    DONE
}

data class SquatUiState(
    val status: SquatUiStatus = SquatUiStatus.START,
)

@HiltViewModel
class SquatViewModel @Inject constructor() : ViewModel() {
    private val _uiState = MutableStateFlow(SquatUiState())
    val uiState: StateFlow<SquatUiState> = _uiState.asStateFlow()

    fun nextState() {
        _uiState.update { state ->
            when (state.status) {
                SquatUiStatus.START -> state.copy(status = SquatUiStatus.IN_PROGRESS)
                SquatUiStatus.IN_PROGRESS -> state.copy(status = SquatUiStatus.DONE)
                SquatUiStatus.DONE -> state
            }
        }
    }
}
