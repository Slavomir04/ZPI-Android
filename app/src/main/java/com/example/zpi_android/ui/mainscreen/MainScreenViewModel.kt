package com.example.zpi_android.ui.mainscreen

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class MainScreenUiState(
    val name: String = "",
    val symmetryPercent: Double? = null,
    val connectedSensors: Int? = null,
    val totalSensors: Int? = null,
    val axisDeviationDegrees: Double? = null,
    val completedSets: Int? = null,
    val plannedSets: Int? = null,
)

@HiltViewModel
class MainScreenViewModel @Inject constructor() : ViewModel() {
    private val _uiState = MutableStateFlow(MainScreenUiState())
    val uiState: StateFlow<MainScreenUiState> = _uiState.asStateFlow()

    fun onUserNameChanged(name: String) {
        _uiState.update { it.copy(name = name.trim()) }
    }
}
