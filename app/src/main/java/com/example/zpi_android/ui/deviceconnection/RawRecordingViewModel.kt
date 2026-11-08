package com.example.zpi_android.ui.deviceconnection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.zpi_android.data.recording.RawRecordingState
import com.example.zpi_android.data.recording.RawSampleRecorder
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Gotowe etykiety nagrań – szybki wybór na telefonie zamiast pisania. */
val RAW_RECORDING_LABELS = listOf("bezruch", "powolne", "szybkie", "z-pauzami", "rozlaczenie", "inne")

/** Stan panelu nagrywania na ekranie urządzeń. */
data class RawRecordingUiState(
    /** Stan rejestratora. */
    val recorder: RawRecordingState = RawRecordingState(),
    /** Wybrana etykieta następnego nagrania. */
    val selectedLabel: String = RAW_RECORDING_LABELS.first(),
    /** Plik do udostępnienia – ekran otwiera arkusz udostępniania i potwierdza [RawRecordingViewModel.onShareHandled]. */
    val fileToShare: File? = null,
)

/**
 * Panel deweloperski „Nagrywanie surowych próbek”: start / znacznik / stop i udostępnienie pliku CSV.
 * Samo nagrywanie żyje w [RawSampleRecorder] (zasięg aplikacji), więc trwa także po wyjściu z ekranu.
 */
@HiltViewModel
class RawRecordingViewModel @Inject constructor(
    private val recorder: RawSampleRecorder,
) : ViewModel() {

    private val selectedLabel = MutableStateFlow(RAW_RECORDING_LABELS.first())
    private val fileToShare = MutableStateFlow<File?>(null)

    /** Stan panelu. */
    val uiState: StateFlow<RawRecordingUiState> =
        combine(recorder.state, selectedLabel, fileToShare) { recorderState, label, share ->
            RawRecordingUiState(recorderState, label, share)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RawRecordingUiState())

    /** Wybór etykiety następnego nagrania. */
    fun onSelectLabel(label: String) {
        selectedLabel.value = label
    }

    /** Start nagrywania z wybraną etykietą. */
    fun onStart() {
        viewModelScope.launch { recorder.start(selectedLabel.value) }
    }

    /** Następny odcinek nagrania. */
    fun onMarker() = recorder.nextMarker()

    /** Zatrzymanie nagrania i od razu udostępnienie pliku. */
    fun onStopAndShare() {
        viewModelScope.launch { recorder.stop()?.let { fileToShare.value = it } }
    }

    /** Ponowne udostępnienie ostatniego nagrania. */
    fun onShareLast() {
        fileToShare.value = recorder.state.value.lastFile?.takeIf { it.exists() }
    }

    /** Ekran otworzył arkusz udostępniania. */
    fun onShareHandled() {
        fileToShare.value = null
    }
}
