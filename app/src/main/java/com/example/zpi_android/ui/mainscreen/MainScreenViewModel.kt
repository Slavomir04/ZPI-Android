package com.example.zpi_android.ui.mainscreen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.ble.DeviceConnectionState
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.data.exercise.ExerciseHistory
import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.data.exercise.isVisibleInHistory
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.ui.exercise.TemplateListItem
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
    /** Czy dane są jeszcze wczytywane. */
    val isLoading: Boolean = true,
    /** Bieżący tydzień w liczbach. */
    val week: WeekSummary = WeekSummary(trainings = 0, sets = 0, volumeKg = null, includesSimulated = false),
    /** Najnowszy trening z co najmniej jedną serią (albo zakończony bez wyników); `null` = brak treningów. */
    val lastTraining: HistoryEntry? = null,
    /** Do 3 własnych szablonów do szybkiego startu (ostatnio używane na górze). */
    val quickStart: List<TemplateListItem> = emptyList(),
    /** Liczba połączonych modułów. */
    val connectedDevices: Int = 0,
    /** Czy użytkownik jest zalogowany. */
    val isSignedIn: Boolean = false,
    /** Komunikat błędu do pokazania albo `null`. */
    val errorMessage: String? = null,
)

/**
 * Ekran Start: tydzień w liczbach, ostatni trening, szybki start i stan modułów.
 * Dane z tych samych źródeł co Historia (ExerciseHistory), lista szablonów i IBleSensorManager.
 */
@HiltViewModel
class MainScreenViewModel @Inject constructor(
    history: ExerciseHistory,
    templateRepository: IExerciseTemplateRepository,
    authRepository: IAuthRepository,
    sensors: IBleSensorManager,
) : ViewModel() {

    private val userName = MutableStateFlow("")
    private val errorMessage = MutableStateFlow<String?>(null)

    /** `null` = jeszcze wczytujemy. */
    private val entries: Flow<List<HistoryEntry>?> = history.observeAll()
        .map<List<HistoryEntry>, List<HistoryEntry>?> { list -> list.filter { it.isVisibleInHistory() } }
        .onStart { emit(null) }
        .catch { error ->
            errorMessage.value = "Nie udało się wczytać historii (${error.message})"
            emit(emptyList())
        }

    /** Szablony są tylko do szybkiego startu – jeśli się nie wczytają, reszta ekranu działa. */
    private val templates: Flow<List<ExerciseTemplate>> = templateRepository.observeAvailable()
        .onStart { emit(emptyList()) }
        .catch { emit(emptyList()) }

    private val connectedDevices: Flow<Int> = sensors.connectionStatesFlow
        .map { states -> states.values.count { it == DeviceConnectionState.DEVICE_STATE_CONNECTED } }
        .onStart { emit(0) }
        .catch { emit(0) }

    private data class Sources(val entries: List<HistoryEntry>?, val templates: List<ExerciseTemplate>, val connected: Int)

    /** Stan ekranu Start. */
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

    /** Zamyka komunikat błędu. */
    fun dismissError() {
        errorMessage.value = null
    }
}
