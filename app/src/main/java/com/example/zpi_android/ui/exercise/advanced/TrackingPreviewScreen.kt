package com.example.zpi_android.ui.exercise.advanced

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.domain.exercise.AdvancedTrackingSettings
import com.example.zpi_android.ui.common.charts.ChartColors
import com.example.zpi_android.ui.common.charts.ChartSeries
import com.example.zpi_android.ui.common.charts.GimuLineChart
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.InfoChip
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.exercise.session.VelocityStatusUi
import com.example.zpi_android.ui.theme.Red400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate950

/**
 * „Testuj ustawienia”: suwaki ustawień zaawansowanych i podgląd na żywo, jak moduły analizy na nie reagują.
 *
 * @param onClose zamknięcie bez zapisu
 * @param onSave zapis – ekran oddaje ustawienia edytorowi (patrz [ADVANCED_RESULT_KEY]) i się zamyka
 * @param onOpenDevices przejście do ekranu urządzeń, gdy nie ma połączonego modułu
 */
@Composable
fun TrackingPreviewRoute(
    onClose: () -> Unit,
    onSave: (AdvancedTrackingSettings) -> Unit,
    onOpenDevices: () -> Unit,
    viewModel: TrackingPreviewViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.resultToReturn) {
        state.resultToReturn?.let(onSave)
    }
    TrackingPreviewScreen(
        state = state,
        onSliderChange = viewModel::onSliderChange,
        onReset = viewModel::onReset,
        onSave = viewModel::onSave,
        onBack = onClose,
        onOpenDevices = onOpenDevices,
    )
}

/** Widok ekranu „Testuj ustawienia” dla gotowego [TrackingPreviewUiState]. */
@Composable
fun TrackingPreviewScreen(
    state: TrackingPreviewUiState,
    onSliderChange: (String, Float) -> Unit,
    onReset: () -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
    onOpenDevices: () -> Unit,
) {
    Scaffold(containerColor = Slate950, topBar = { BackTopBar(onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader(
                "Testuj ustawienia",
                "Wykonaj kilka powtórzeń z pauzami i sprawdź, czy są dobrze wykrywane. Zmiana suwaka uruchamia pomiar od nowa.",
            )

            if (state.connectedDevices == 0) {
                AppPanel(borderColor = Red400.copy(alpha = 0.6f)) {
                    Text("Brak połączonego modułu – podgląd nie ma danych.", color = Slate200, fontSize = 14.sp)
                    OutlinedButton(onClick = onOpenDevices) { Text("Połącz moduł", color = Slate200) }
                }
            } else {
                LiveStatus(state)
                PreviewCharts(state)
                EventsPanel(state.events)
            }

            AdvancedSettingsSliders(state.settings, onChange = onSliderChange, onReset = onReset)

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).height(52.dp)) {
                    Text("Anuluj", color = Slate200)
                }
                Button(onClick = onSave, enabled = state.hasChanges, modifier = Modifier.weight(1f).height(52.dp)) {
                    Text("Zapisz w szablonie", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun LiveStatus(state: TrackingPreviewUiState) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        InfoChip("Powtórzenia: ${state.repCount}", accent = true)
        InfoChip("Pauzy: ${state.pauseCount}")
        InfoChip(
            when {
                state.velocityStatus == VelocityStatusUi.CALIBRATING -> "Kalibracja…"
                state.velocityStatus == VelocityStatusUi.UNRELIABLE -> "Prędkość niepewna"
                state.isPaused -> "Pauza"
                state.isMoving -> "Ruch"
                else -> "Bezruch"
            },
        )
    }
}

/**
 * Dwa wykresy ostatnich 10 s: prędkość pionowa i wygładzone przyspieszenie z liniami progów z suwaków –
 * widać, kiedy sygnał przekracza „próg startu ruchu” i kiedy schodzi poniżej „tolerancji bezruchu”.
 */
@Composable
private fun PreviewCharts(state: TrackingPreviewUiState) {
    val points = state.points
    val x = points.map { it.timeSeconds }
    AppPanel {
        PanelTitle("Prędkość pionowa", "Ostatnie 10 s · powyżej zera w górę, poniżej w dół")
        GimuLineChart(
            x = x,
            series = listOf(ChartSeries("Prędkość", points.map { it.velocity }, ChartColors.Primary)),
            yUnit = "m/s",
            xUnit = "s",
            minY = null,
        )
    }
    AppPanel {
        PanelTitle("Przyspieszenie ruchu i progi", "Ostatnie 10 s · linie: próg startu ruchu i tolerancja bezruchu")
        GimuLineChart(
            x = x,
            series = listOf(
                ChartSeries("Przyspieszenie", points.map { it.acceleration }, ChartColors.Primary),
                ChartSeries("Start ruchu", List(points.size) { state.settings.repStartThresholdMs2.toDouble() }, ChartColors.Warning),
                ChartSeries("Bezruch", List(points.size) { state.settings.stillnessToleranceMs2.toDouble() }, ChartColors.Secondary),
            ),
            yUnit = "m/s²",
            xUnit = "s",
        )
    }
}

@Composable
private fun EventsPanel(events: List<String>) {
    AppPanel(contentSpacing = 6.dp) {
        PanelTitle("Zdarzenia", "Najnowsze na górze")
        if (events.isEmpty()) {
            Text("Jeszcze nic – zacznij ruch.", color = Slate400, fontSize = 13.sp)
        } else {
            events.forEach { Text(it, color = Slate200, fontSize = 13.sp) }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 1800)
@Composable
private fun TrackingPreviewScreenPreview() {
    TrackingPreviewScreen(
        state = TrackingPreviewUiState(
            settings = AdvancedTrackingSettings(stillnessToleranceMs2 = 0.8f),
            connectedDevices = 1,
            points = List(100) { i ->
                val t = i / 10.0
                PreviewPoint(t, kotlin.math.sin(t * 2) * 0.8, kotlin.math.abs(kotlin.math.cos(t * 2)) * 3)
            },
            repCount = 3,
            pauseCount = 1,
            velocityStatus = VelocityStatusUi.MEASURING,
            events = listOf("Powtórzenie 3 · śr. w górę 0.78 m/s", "Pauza – koniec (1.4 s)", "Powtórzenie 2 · śr. w górę 0.81 m/s"),
        ),
        onSliderChange = { _, _ -> },
        onReset = {},
        onSave = {},
        onBack = {},
        onOpenDevices = {},
    )
}
