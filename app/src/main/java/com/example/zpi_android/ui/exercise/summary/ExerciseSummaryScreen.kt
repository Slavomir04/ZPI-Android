package com.example.zpi_android.ui.exercise.summary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.RepSymmetryRecord
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.SymmetryRecord
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TraceRecord
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.totals
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.exercise.formatDateTime
import com.example.zpi_android.ui.theme.Red400
import com.example.zpi_android.ui.theme.Slate300
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate950
import com.example.zpi_android.ui.theme.Cyan400

/** Podsumowanie całego ćwiczenia: agregaty, wykresy i lista serii (każda otwiera swoje szczegóły). */
@Composable
fun ExerciseSummaryRoute(
    onBack: () -> Unit,
    onOpenSet: (exerciseId: String, setNumber: Int) -> Unit,
    viewModel: ExerciseSummaryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ExerciseSummaryScreen(state, onBack, onOpenSet = { onOpenSet(state.exerciseId, it) }, onDismissMessage = viewModel::dismissMessage)
}

/** Szczegóły jednej serii (z podsumowania ćwiczenia) – ten sam widok co po serii w treningu, z korektą. */
@Composable
fun SetSummaryRoute(onBack: () -> Unit, viewModel: ExerciseSummaryViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SetSummaryScreen(state, onBack, onCorrect = viewModel::correctSet, onDismissMessage = viewModel::dismissMessage)
}

/** Widok podsumowania ćwiczenia dla gotowego [ExerciseSummaryUiState]. */
@Composable
fun ExerciseSummaryScreen(
    state: ExerciseSummaryUiState,
    onBack: () -> Unit,
    onOpenSet: (Int) -> Unit,
    onDismissMessage: () -> Unit,
) {
    SummaryScaffold(state, onBack, onDismissMessage) { result ->
        ScreenHeader(state.name, state.startedAtEpochMs?.let { "Wykonano ${formatDateTime(it)}" } ?: "")
        if (state.isSimulated) TestInfo("Dane testowe (symulowane moduły albo generator) – to nie jest pomiar.")
        if (state.templateDeleted) Text("Szablon tego ćwiczenia został usunięty – trening zostaje w historii.", color = Slate400, fontSize = 12.sp)
        if (state.status == Exercise.Status.IN_PROGRESS) Text("Ćwiczenie nie zostało zakończone – widać serie zapisane do tej pory.", color = Slate400, fontSize = 12.sp)
        ExerciseTotalsContent(result, state.totals ?: result.totals())
        AppPanel(contentSpacing = 10.dp) {
            PanelTitle("Serie", "Dotknij serii, aby zobaczyć szczegóły i poprawić wynik")
            result.sets.forEach { set -> SetListRow(set, result.template.settings, onClick = { onOpenSet(set.setNumber) }) }
        }
    }
}

/** Widok szczegółów serii dla gotowego [ExerciseSummaryUiState]. */
@Composable
fun SetSummaryScreen(
    state: ExerciseSummaryUiState,
    onBack: () -> Unit,
    onCorrect: (setNumber: Int, reps: Int?, weightKg: Double?) -> Unit,
    onDismissMessage: () -> Unit,
) {
    SummaryScaffold(state, onBack, onDismissMessage) { result ->
        val set = state.selectedSet
        if (set == null) {
            AppPanel { EmptyState("Nie znaleziono serii", "Seria mogła nie zostać zapisana.") }
            return@SummaryScaffold
        }
        ScreenHeader("Seria ${set.setNumber} z ${result.sets.size}", state.name)
        SetSummaryContent(
            set,
            result.template.settings,
            editable = true,
            onCorrect = { reps, weight -> onCorrect(set.setNumber, reps, weight) },
            charts = state.charts?.forSet(set.setNumber),
        )
    }
}

/** Wspólna rama: wczytywanie, brak ćwiczenia, brak wyniku, komunikat błędu. */
@Composable
private fun SummaryScaffold(
    state: ExerciseSummaryUiState,
    onBack: () -> Unit,
    onDismissMessage: () -> Unit,
    content: @Composable (ExerciseResult) -> Unit,
) {
    Scaffold(containerColor = Slate950, topBar = { BackTopBar(onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.message?.let { message ->
                AppPanel(borderColor = Red400, contentSpacing = 4.dp) {
                    Text(message, color = Red400, fontSize = 13.sp)
                    TextButton(onClick = onDismissMessage, modifier = Modifier.align(Alignment.End)) { Text("OK", color = Slate300) }
                }
            }
            val result = state.result
            when {
                state.isLoading -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cyan400) }
                state.notFound -> AppPanel { EmptyState("Nie znaleziono ćwiczenia", "Mogło zostać usunięte.") }
                result == null -> AppPanel {
                    EmptyState("Brak wyników", "To ćwiczenie zapisano bez wyników analizy (np. przed ich wprowadzeniem albo po restarcie aplikacji, zanim baza zaczęła je przechowywać).")
                }
                else -> content(result)
            }
        }
    }
}

@Composable
private fun TestInfo(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TestBadge("SYMULACJA")
        Text(text, color = Slate400, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---------------------------------------------------------------------------------------------
// Podgląd
// ---------------------------------------------------------------------------------------------

internal val previewResult = ExerciseResult(
    template = TemplateSnapshot(
        templateId = "t",
        name = "Wyciskanie na ławce",
        settings = TrackingSettingsStep(movementDynamics = true, repCounting = true, pauseTracking = true, symmetryTracking = true),
        plannedSets = listOf(SetStep(8, 60.0), SetStep(8, 60.0), SetStep(6, 70.0)),
    ),
    sideAssignment = SideAssignment("SIM-01", "SIM-02", SideAssignment.Method.SIMULATED_BUTTON),
    simulated = true,
    startedAtEpochMs = 1_790_000_000_000,
    finishedAtEpochMs = 1_790_000_420_000,
    sets = (1..3).map { number ->
        SetRecord(
            setNumber = number,
            plannedReps = if (number < 3) 8 else 6,
            plannedWeightKg = if (number < 3) 60.0 else 70.0,
            detectedReps = when (number) { 2 -> 10; 3 -> 5; else -> 8 }, // seria 2: wykryto więcej niż w planie
            correctedReps = if (number == 3) 6 else null,
            startedAtEpochMs = 1_790_000_000_000 + number * 120_000L,
            durationMs = 38_000 + number * 2_000L,
            pauses = listOf(PauseRecord(12_000, 2_400)),
            peakAccelerationMs2 = 5.2f - number * 0.3f,
            reps = (1..8).map { RepRecord(it, it * 2_400L, it * 2_400L + 2_000, 5f - it * 0.15f) },
            symmetry = SymmetryRecord("test-peak-ratio-1", true, (1..8).map { RepSymmetryRecord(it, 84 + it % 4, if (it % 3 == 0) BodySide.LEFT else BodySide.RIGHT) }),
            trace = TraceRecord(100, left = List(200) { (kotlin.math.abs(kotlin.math.sin(it / 6.0)) * 4).toFloat() }, right = List(200) { (kotlin.math.abs(kotlin.math.sin(it / 6.0)) * 3.4).toFloat() }),
        )
    },
)

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 1600)
@Composable
private fun ExerciseSummaryPreview() {
    ExerciseSummaryScreen(
        state = ExerciseSummaryUiState(isLoading = false, exerciseId = "e", name = "Wyciskanie na ławce", startedAtEpochMs = previewResult.startedAtEpochMs, result = previewResult, totals = previewResult.totals(), isSimulated = true),
        onBack = {},
        onOpenSet = {},
        onDismissMessage = {},
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 1800)
@Composable
private fun SetSummaryPreview() {
    SetSummaryScreen(
        state = ExerciseSummaryUiState(isLoading = false, exerciseId = "e", name = "Wyciskanie na ławce", result = previewResult, selectedSetNumber = 2),
        onBack = {},
        onCorrect = { _, _, _ -> },
        onDismissMessage = {},
    )
}
