package com.example.zpi_android.ui.exercise.session

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.ui.common.components.AppConfirmDialog
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.InfoChip
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.exercise.describe
import com.example.zpi_android.ui.exercise.formatAcceleration
import com.example.zpi_android.ui.exercise.formatClock
import com.example.zpi_android.ui.exercise.formatPause
import com.example.zpi_android.ui.exercise.formatSeconds
import com.example.zpi_android.ui.exercise.labels
import com.example.zpi_android.ui.exercise.setsCountLabel
import com.example.zpi_android.ui.theme.*
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Górna granica skali wskaźnika dynamiki (m/s²). Do uzgodnienia z modułem analizy. */
private const val DYNAMICS_SCALE_MAX = 15f

@Composable
fun ExerciseSessionRoute(
    onClose: () -> Unit,
    viewModel: ExerciseSessionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.isClosed) {
        if (state.isClosed) onClose()
    }
    ExerciseSessionScreen(state = state, onAction = viewModel::onAction)
}

@Composable
fun ExerciseSessionScreen(
    state: ExerciseSessionUiState,
    onAction: (ExerciseSessionAction) -> Unit,
) {
    var showExitDialog by remember { mutableStateOf(false) }

    // Potwierdzenie potrzebne tylko wtedy, gdy jest co stracić: trwa seria albo są już wyniki.
    val needsExitConfirmation = state.phase == SessionPhase.IN_SET ||
        (state.phase == SessionPhase.READY && state.results.isNotEmpty())

    fun requestExit() {
        if (state.isFinishing) return
        if (needsExitConfirmation) showExitDialog = true else onAction(ExerciseSessionAction.FinishExercise)
    }

    // Systemowy przycisk „wstecz” nie zamyka treningu bez pytania.
    BackHandler { requestExit() }

    // Ekran nie wygasa w trakcie treningu (telefon zwykle leży obok, nikt go nie dotyka).
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Scaffold(containerColor = Slate950, topBar = { BackTopBar(onBack = { requestExit() }) }) { padding ->
        when (state.phase) {
            SessionPhase.LOADING -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Cyan400)
            }

            SessionPhase.NOT_FOUND -> Column(
                Modifier.fillMaxSize().padding(padding).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                EmptyState("Nie znaleziono szablonu", "Szablon mógł zostać usunięty.")
                OutlinedButton(onClick = { onAction(ExerciseSessionAction.FinishExercise) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Wróć")
                }
            }

            else -> Column(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ScreenHeader(
                    title = state.template?.name.orEmpty(),
                    subtitle = when (state.phase) {
                        SessionPhase.FINISHED -> "Trening ukończony"
                        SessionPhase.IN_SET -> "Seria ${state.currentSetNumber} z ${state.totalSets} · w trakcie"
                        else -> "Seria ${state.currentSetNumber} z ${state.totalSets}"
                    },
                )
                SetProgressBar(
                    total = state.totalSets,
                    completed = state.results.size,
                    inSet = state.phase == SessionPhase.IN_SET,
                )

                state.message?.let { message ->
                    MessageBanner(message, onDismiss = { onAction(ExerciseSessionAction.DismissMessage) })
                }

                when (state.phase) {
                    SessionPhase.READY -> ReadyContent(state, onStartSet = { onAction(ExerciseSessionAction.StartSet) })
                    SessionPhase.IN_SET -> LiveContent(state, onEndSet = { onAction(ExerciseSessionAction.EndSet) })
                    SessionPhase.FINISHED -> FinishedContent(state, onFinish = { onAction(ExerciseSessionAction.FinishExercise) })
                    else -> Unit
                }

                if (state.phase != SessionPhase.FINISHED) {
                    TextButton(
                        onClick = { requestExit() },
                        enabled = !state.isFinishing,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text("Zakończ ćwiczenie", color = Red400, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (showExitDialog) {
        AppConfirmDialog(
            title = "Zakończyć ćwiczenie?",
            text = if (state.phase == SessionPhase.IN_SET) {
                "Trwająca seria zostanie zakończona, a pozostałe serie pominięte. Wykonane serie zostaną zapisane."
            } else {
                "Pozostałe serie zostaną pominięte. Wykonane serie zostaną zapisane."
            },
            confirmLabel = "Zakończ",
            destructive = true,
            onConfirm = {
                showExitDialog = false
                onAction(ExerciseSessionAction.FinishExercise)
            },
            onDismiss = { showExitDialog = false },
        )
    }

    if (state.saveFailed) {
        AppConfirmDialog(
            title = "Nie udało się zapisać treningu",
            text = state.message ?: "Spróbuj ponownie albo zamknij bez zapisu.",
            confirmLabel = "Spróbuj ponownie",
            dismissLabel = "Zamknij bez zapisu",
            onConfirm = { onAction(ExerciseSessionAction.FinishExercise) },
            onDismiss = { onAction(ExerciseSessionAction.CloseWithoutSaving) },
        )
    }
}

@Composable
private fun MessageBanner(message: String, onDismiss: () -> Unit) {
    AppPanel(borderColor = Red400, contentSpacing = 4.dp) {
        Text(message, color = Red400, fontSize = 13.sp, lineHeight = 18.sp)
        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("OK", color = Slate300) }
    }
}

// ---------------------------------------------------------------------------------------------
// Etap READY – przerwa przed kolejną serią
// ---------------------------------------------------------------------------------------------

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ReadyContent(state: ExerciseSessionUiState, onStartSet: () -> Unit) {
    AppPanel {
        PanelTitle("Seria ${state.currentSetNumber}", "Plan: ${(state.currentPlan ?: SetStep()).describe()}")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            state.settings.labels().forEach { InfoChip(it, accent = true) }
        }
        DeviceStatus(state)
        Button(
            onClick = onStartSet,
            enabled = state.canStartSet,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text("Rozpocznij serię ${state.currentSetNumber}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
    state.results.lastOrNull()?.let { last ->
        AppPanel {
            PanelTitle("Poprzednia seria")
            SetResultRow(last)
        }
    }
}

/** Informacja o modułach: ile połączonych i których wymaganych brakuje. */
@Composable
private fun DeviceStatus(state: ExerciseSessionUiState) {
    val connected = state.connectedDeviceIds.size
    Text(
        if (connected == 0) "Brak połączonych modułów pomiarowych" else "Połączone moduły: $connected",
        color = if (connected == 0) Red400 else Slate400,
        fontSize = 12.sp,
    )
    if (state.missingDeviceNames.isNotEmpty()) {
        Text(
            "Niepołączone moduły wymagane przez szablon: ${state.missingDeviceNames.joinToString()}",
            color = Red400,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Etap IN_SET – podgląd na żywo; widoczne kafelki zależą od ustawień szablonu
// ---------------------------------------------------------------------------------------------

@Composable
private fun LiveContent(state: ExerciseSessionUiState, onEndSet: () -> Unit) {
    val live = state.live
    val settings = state.settings

    if (!live.sensorsConnected) ConnectionLostBanner()

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Plan: ${(state.currentPlan ?: SetStep()).describe()}", color = Slate400, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text("Czas serii ${formatClock(live.setElapsedMs)}", color = Slate300, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }

    if (settings.movementDynamics) {
        AppPanel {
            PanelTitle("Dynamika ruchu", "Bieżące przyspieszenie ruchu")
            SpeedGauge(
                value = live.dynamics,
                maxValue = DYNAMICS_SCALE_MAX,
                unit = "m/s²",
                peakValue = live.peakDynamics,
                valueFormatter = ::formatAcceleration,
                modifier = Modifier.fillMaxWidth(0.9f).align(Alignment.CenterHorizontally),
            )
            Text(
                "Maks. w serii: ${formatAcceleration(live.peakDynamics)} m/s²",
                color = Slate400,
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }

    if (settings.repCounting || settings.pauseTracking) {
        // IntrinsicSize.Min + fillMaxHeight = oba kafelki mają wysokość wyższego z nich.
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (settings.repCounting) {
                RepCounterTile(live.repCount, state.currentPlan?.reps, Modifier.weight(1f).fillMaxHeight())
            }
            if (settings.pauseTracking) {
                PauseTimerTile(live, settings.pauseThresholdMillis, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }

    Button(
        onClick = onEndSet,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Slate200, contentColor = Slate950),
    ) {
        Text("Zakończ serię", fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
private fun RepCounterTile(repCount: Int, plannedReps: Int?, modifier: Modifier = Modifier) {
    val goalReached = plannedReps != null && repCount >= plannedReps
    AppPanel(modifier, borderColor = if (goalReached) Cyan400 else Slate800, contentSpacing = 4.dp) {
        Text("Powtórzenia", color = Slate400, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$repCount", color = Cyan400, fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Black)
            if (plannedReps != null) {
                Text(" / $plannedReps", color = Slate400, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
            }
        }
        Text(if (goalReached) "Cel serii osiągnięty" else "Wykrywane automatycznie", color = Slate500, fontSize = 11.sp)
    }
}

@Composable
private fun PauseTimerTile(live: LiveSetUiState, thresholdMillis: Int, modifier: Modifier = Modifier) {
    val overThreshold = live.isPauseOverThreshold
    val hasValue = live.isPauseActive || live.pauseElapsedMs > 0
    val valueText = if (hasValue) formatPause(live.pauseElapsedMs) else "—"
    val valueSize = 30.sp // mieści „12,3 s” w połowie szerokości ekranu 360 dp

    AppPanel(modifier, borderColor = if (overThreshold) Red400 else Slate800, contentSpacing = 4.dp) {
        Text("Pauza · próg ${formatSeconds(thresholdMillis)} s", color = Slate400, fontSize = 12.sp)
        Box(Modifier.height(60.dp), contentAlignment = Alignment.CenterStart) {
            when {
                overThreshold -> BlinkingText(valueText, Red400, valueSize)
                live.isPauseActive -> Text(valueText, color = Slate200, fontSize = valueSize, fontWeight = FontWeight.Black, maxLines = 1)
                else -> Text(valueText, color = Slate500, fontSize = valueSize, fontWeight = FontWeight.Black, maxLines = 1)
            }
        }
        Text(
            when {
                live.isPauseActive -> "Trwa pauza"
                hasValue -> "Ostatnia · najdłuższa ${formatPause(live.longestPauseMs)}"
                else -> "Brak pauzy"
            },
            color = Slate500,
            fontSize = 11.sp,
        )
    }
}

/**
 * Mrugający tekst. Przezroczystość zmienia się w `graphicsLayer`, czyli na etapie rysowania –
 * animacja nie wymusza ponownej kompozycji całego kafelka 60 razy na sekundę.
 */
@Composable
private fun BlinkingText(text: String, color: Color, fontSize: TextUnit) {
    val transition = rememberInfiniteTransition(label = "pauseBlink")
    val blinkAlpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 450), repeatMode = RepeatMode.Reverse),
        label = "pauseBlinkAlpha",
    )
    Text(
        text,
        modifier = Modifier.graphicsLayer { alpha = blinkAlpha },
        color = color,
        fontSize = fontSize,
        fontWeight = FontWeight.Black,
        maxLines = 1,
    )
}

@Composable
private fun ConnectionLostBanner() {
    AppPanel(borderColor = Red400, contentSpacing = 4.dp) {
        Text("Utracono połączenie z czujnikiem", color = Red400, fontWeight = FontWeight.Bold)
        Text(
            "Pomiary z tego fragmentu serii mogą być niepełne. Sprawdź moduł i jego zasięg.",
            color = Slate400,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Etap FINISHED – podsumowanie
// ---------------------------------------------------------------------------------------------

@Composable
private fun FinishedContent(state: ExerciseSessionUiState, onFinish: () -> Unit) {
    AppPanel {
        PanelTitle(
            "Podsumowanie",
            "${setsCountLabel(state.results.size)} · łączny czas serii ${formatClock(state.results.sumOf { it.durationMs })}",
        )
        state.results.forEachIndexed { index, result ->
            if (index > 0) HorizontalDivider(color = Slate800)
            SetResultRow(result)
        }
    }
    Button(onClick = onFinish, enabled = !state.isFinishing, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        if (state.isFinishing) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Text("Zapisz i zakończ", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun SetResultRow(result: SetResult) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Seria ${result.setNumber}", color = Slate200, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(formatClock(result.durationMs), color = Slate400, fontSize = 12.sp)
        }
        Text("Plan: ${result.plan.describe()}", color = Slate500, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            result.reps?.let { InfoChip("$it powt.", accent = true) }
            result.peakDynamics?.let { InfoChip("maks. ${formatAcceleration(it)} m/s²", accent = true) }
            result.longestPauseMs?.let { InfoChip(if (it > 0) "najdł. pauza ${formatPause(it)}" else "bez pauz", accent = true) }
        }
    }
}

/** Pasek postępu z segmentem na każdą serię: wykonana / trwająca / zaplanowana. */
@Composable
private fun SetProgressBar(total: Int, completed: Int, inSet: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { index ->
            val color = when {
                index < completed -> Cyan400
                index == completed && inSet -> Cyan400.copy(alpha = 0.45f)
                else -> Slate800
            }
            Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(color))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Podglądy (Android Studio → Split/Design)
// ---------------------------------------------------------------------------------------------

private val previewPlan = TrainingPlan(
    sets = listOf(SetStep(8, 60.0), SetStep(8, 60.0), SetStep(6, 70.0), SetStep(6, 70.0)),
    settings = TrackingSettingsStep(movementDynamics = true, repCounting = true, pauseTracking = true, pauseThresholdMillis = 4_000),
)

@OptIn(ExperimentalTime::class)
private val previewTemplate = ExerciseTemplate(
    id = "preview",
    userId = "me",
    name = "Przysiad ze sztangą",
    sequenceJson = previewPlan.toSequence(),
    createdAt = Instant.fromEpochMilliseconds(0),
)

private val previewResults = listOf(
    SetResult(1, SetStep(8, 60.0), 41_000, 8, 6.4f, 3_200),
    SetResult(2, SetStep(8, 60.0), 44_500, 8, 5.9f, 0),
    SetResult(3, SetStep(6, 70.0), 38_100, 6, 5.1f, 4_900),
    SetResult(4, SetStep(6, 70.0), 40_300, 5, 4.6f, 6_100),
)

@Preview(name = "Seria w trakcie – pauza ponad progiem", showBackground = true, backgroundColor = 0xFF020617, heightDp = 1000)
@Composable
private fun LivePreview() {
    ZpiandroidTheme {
        ExerciseSessionScreen(
            state = ExerciseSessionUiState(
                phase = SessionPhase.IN_SET,
                template = previewTemplate,
                plan = previewPlan,
                currentSetIndex = 1,
                results = previewResults.take(1),
                connectedDeviceIds = setOf("SIM-IMU-1"),
                live = LiveSetUiState(
                    setElapsedMs = 27_400,
                    repCount = 5,
                    dynamics = 4.7f,
                    peakDynamics = 6.8f,
                    isPauseActive = true,
                    pauseElapsedMs = 5_300,
                    isPauseOverThreshold = true,
                    longestPauseMs = 5_300,
                ),
            ),
            onAction = {},
        )
    }
}

@Preview(name = "Przerwa między seriami", showBackground = true, backgroundColor = 0xFF020617, heightDp = 800)
@Composable
private fun ReadyPreview() {
    ZpiandroidTheme {
        ExerciseSessionScreen(
            state = ExerciseSessionUiState(
                phase = SessionPhase.READY,
                template = previewTemplate,
                plan = previewPlan,
                currentSetIndex = 2,
                results = previewResults.take(2),
                connectedDeviceIds = setOf("SIM-IMU-1"),
            ),
            onAction = {},
        )
    }
}

@Preview(name = "Podsumowanie", showBackground = true, backgroundColor = 0xFF020617, heightDp = 900)
@Composable
private fun FinishedPreview() {
    ZpiandroidTheme {
        ExerciseSessionScreen(
            state = ExerciseSessionUiState(
                phase = SessionPhase.FINISHED,
                template = previewTemplate,
                plan = previewPlan,
                currentSetIndex = 4,
                results = previewResults,
            ),
            onAction = {},
        )
    }
}
