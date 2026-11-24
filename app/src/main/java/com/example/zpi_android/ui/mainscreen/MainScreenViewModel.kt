package com.example.zpi_android.ui.mainscreen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.ui.exercise.TemplateListItem
import com.example.zpi_android.ui.history.ExerciseHistory
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.ui.history.startedAtEpochMs
import com.example.zpi_android.ui.history.isVisibleInHistory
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

data class MainScreenUiState(
    val name: String = "",
    val isLoading: Boolean = true,
    val week: WeekSummary = WeekSummary(trainings = 0, sets = 0, volumeKg = null, includesSimulated = false),
    val lastTraining: Exercise? = null,
    val quickStart: List<TemplateListItem> = emptyList(),
    val connectedDevices: Int = 0,
    val isSignedIn: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class MainScreenViewModel @Inject constructor(
    history: ExerciseHistory,
    templateRepository: IExerciseTemplateRepository,
    authRepository: IAuthRepository,
    sensors: IBleSensorManager,
) : ViewModel() {

    private val userName = MutableStateFlow("")
    private val errorMessage = MutableStateFlow<String?>(null)

    private val entries: Flow<List<Exercise>?> = history.observeAll()
        .map<List<Exercise>, List<Exercise>?> { list -> list.filter { it.isVisibleInHistory() } }
        .onStart { emit(null) }
        .catch { error ->
            errorMessage.value = "Nie udało się wczytać historii (${error.message})"
            emit(emptyList())
        }

    // Szablony są tylko do szybkiego startu – ich błąd nie blokuje reszty ekranu.
    private val templates: Flow<List<ExerciseTemplate>> = templateRepository.observeAvailable()
        .onStart { emit(emptyList()) }
        .catch { emit(emptyList()) }

    private val connectedDevices: Flow<Int> = sensors.connectionStatesFlow
        .map { states -> states.values.count { it == DeviceConnectionState.DEVICE_STATE_CONNECTED } }
        .onStart { emit(0) }
        .catch { emit(0) }

    private data class Sources(val entries: List<Exercise>?, val templates: List<ExerciseTemplate>, val connected: Int)

    val uiState: StateFlow<MainScreenUiState> =
        combine(
            combine(entries, templates, connectedDevices, ::Sources),
            authRepository.user,
            userName,
            errorMessage,
        ) { sources, user, name, error ->
            val all = sources.entries.orEmpty()
            MainScreenUiState(
                name = name,
                isLoading = sources.entries == null,
                week = weekSummary(all, System.currentTimeMillis(), ZoneId.systemDefault()),
                lastTraining = all.maxByOrNull { it.startedAtEpochMs },
                quickStart = quickStartTemplates(sources.templates, all, user?.id),
                connectedDevices = sources.connected,
                isSignedIn = user != null,
                errorMessage = error,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MainScreenUiState())

    fun onUserNameChanged(name: String) {
        userName.value = name.trim()
    }

    fun dismissError() {
        errorMessage.value = null
    }
}
