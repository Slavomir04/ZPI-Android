package com.example.zpi_android.ui.exercise.training

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.session.DeadLiftSessionState
import com.example.zpi_android.domain.exercise.session.DeadLiftSetResult
import com.example.zpi_android.domain.exercise.session.Repetition
import com.example.zpi_android.domain.module.modules.phase.MovementPhase
import com.example.zpi_android.ui.common.components.AppConfirmDialog
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.exercise.describe
import com.example.zpi_android.ui.exercise.formatClock
import com.example.zpi_android.ui.exercise.formatPause
import com.example.zpi_android.ui.exercise.formatVelocity
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Red400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate300
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate950
import com.example.zpi_android.ui.theme.ZpiandroidTheme
import kotlinx.coroutines.delay

@Composable
fun TrainingRoute(
    onBack: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenMountingGuide: () -> Unit,
    onFinished: (exerciseId: String?) -> Unit,
    viewModel: TrainingViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.stage) {
        if (state.stage == TrainingStage.FINISHED) onFinished(state.finishedExerciseId)
    }
    TrainingScreen(
        state = state,
        actions = TrainingActions(
            onBack = onBack,
            onOpenDevices = onOpenDevices,
            onOpenMountingGuide = onOpenMountingGuide,
            onStartSet = viewModel::startSet,
            onCancelPreparation = viewModel::cancelPreparation,
            onFinishSet = viewModel::finishSet,
            onDiscardSet = viewModel::discardSet,
            onFinishTraining = viewModel::finishTraining,
            onReconnect = viewModel::reconnect,
            onDismissMessage = viewModel::dismissMessage,
        ),
    )
}

data class TrainingActions(
    val onBack: () -> Unit = {},
    val onOpenDevices: () -> Unit = {},
    val onOpenMountingGuide: () -> Unit = {},
    val onStartSet: () -> Unit = {},
    val onCancelPreparation: () -> Unit = {},
    val onFinishSet: () -> Unit = {},
    val onDiscardSet: () -> Unit = {},
    val onFinishTraining: () -> Unit = {},
    val onReconnect: () -> Unit = {},
    val onDismissMessage: () -> Unit = {},
)

@Composable
fun TrainingScreen(state: TrainingUiState, actions: TrainingActions) {
    var leaving by rememberSaveable { mutableStateOf(false) }
    val sounds = rememberTrainingSounds()
    TrainingSoundEffects(state, sounds)

    fun back() {
        when {
            state.isPreparing -> actions.onCancelPreparation()
            state.stage == TrainingStage.IN_SET || state.recordedSets.isNotEmpty() -> leaving = true
            else -> actions.onBack()
        }
    }
    BackHandler(enabled = state.stage != TrainingStage.FINISHED) { back() }

    Scaffold(containerColor = Slate950, topBar = { BackTopBar(onBack = { back() }) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.message?.let { message ->
                AppPanel(borderColor = Red400, contentSpacing = 4.dp) {
                    Text(message, color = Red400, fontSize = 13.sp)
                    TextButton(onClick = actions.onDismissMessage, modifier = Modifier.align(Alignment.End)) { Text("OK", color = Slate300) }
                }
            }
            when (state.stage) {
                TrainingStage.LOADING, TrainingStage.FINISHED -> Progress("Wczytywanie…")
                TrainingStage.UNAVAILABLE -> AppPanel {
                    EmptyState("Nie można rozpocząć treningu", state.unavailableReason.orEmpty())
                    OutlinedButton(onClick = actions.onBack, modifier = Modifier.fillMaxWidth()) { Text("Wróć") }
                }
                TrainingStage.READY -> ReadyContent(state, actions)
                TrainingStage.COUNTDOWN, TrainingStage.CALIBRATING -> PreparationContent(state, actions)
                TrainingStage.IN_SET -> SetContent(state, actions)
                TrainingStage.FINISHING_SET -> Progress("Kończę serię – czekam na ostatnie fazy ruchu…")
                TrainingStage.SAVING -> Progress("Zapisuję trening…")
            }
        }
    }

    if (leaving) {
        if (state.stage == TrainingStage.IN_SET) {
            AppConfirmDialog(
                title = "Seria trwa",
                text = "Zakończ serię, aby zapisać jej wynik, albo ją odrzuć.",
                confirmLabel = "Odrzuć serię",
                destructive = true,
                onConfirm = { leaving = false; actions.onDiscardSet() },
                onDismiss = { leaving = false },
                dismissLabel = "Wróć do serii",
            )
        } else {
            AppConfirmDialog(
                title = "Zakończyć trening?",
                text = "Zapisane serie trafią do historii.",
                confirmLabel = "Zakończ trening",
                onConfirm = { leaving = false; actions.onFinishTraining() },
                onDismiss = { leaving = false },
                dismissLabel = "Zostań",
            )
        }
    }
}

@Composable
private fun ReadyContent(state: TrainingUiState, actions: TrainingActions) {
    val setNumber = state.nextSetNumber
    val setLabel = if (setNumber <= state.plannedSetCount) "Seria $setNumber z ${state.plannedSetCount}" else "Seria dodatkowa ($setNumber)"
    ScreenHeader(state.templateName, setLabel + (state.nextPlannedSet?.let { " · ${it.describe()}" } ?: ""))
    state.lastSet?.let { LastSetPanel(it, state.recordedSets.size) }
    AppPanel(contentSpacing = 8.dp) {
        PanelTitle(
            if (state.connectedDeviceIds.isEmpty()) "Brak połączonego modułu" else "Moduł połączony",
            if (state.connectedDeviceIds.isEmpty()) {
                "Połącz moduł pomiarowy, aby rozpocząć serię."
            } else {
                "Seria użyje modułu ${state.sessionDeviceId?.takeIf { it in state.connectedDeviceIds } ?: state.connectedDeviceIds.first()}."
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.isModuleDisconnected) TextButton(onClick = actions.onReconnect) { Text("Połącz ponownie", color = Cyan400) }
            TextButton(onClick = actions.onOpenDevices) { Text("Urządzenia", color = Cyan400) }
            TextButton(onClick = actions.onOpenMountingGuide) { Text("Instrukcja montażu", color = Cyan400) }
        }
    }
    Text(
        "Postaw sztangę na podłodze. Po starcie aplikacja odliczy czas i skalibruje moduł – nie ruszaj wtedy sztangą.",
        color = Slate400,
        fontSize = 12.sp,
    )
    Button(onClick = actions.onStartSet, enabled = state.canStartSet, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Text("Rozpocznij serię $setNumber", fontWeight = FontWeight.Bold)
    }
    if (state.recordedSets.isNotEmpty()) {
        OutlinedButton(onClick = actions.onFinishTraining, modifier = Modifier.fillMaxWidth()) { Text("Zakończ trening") }
    }
}

@Composable
private fun LastSetPanel(result: DeadLiftSetResult, savedSets: Int) {
    AppPanel(contentSpacing = 6.dp) {
        PanelTitle("Ostatnia seria", "Zapisano serii: $savedSets")
        Text("${result.repetitions.size} powt. · ${formatClock(result.durationMs)}", color = Slate200, fontWeight = FontWeight.Bold)
        result.repetitions.meanConcentricVelocity()?.let { Text("Średnia prędkość w górę: ${formatVelocity(it)} m/s", color = Slate300, fontSize = 13.sp) }
        if (result.bottomPauses.isNotEmpty()) {
            Text("Pauzy na dole: ${result.bottomPauses.size}, łącznie ${formatPause(result.bottomPauses.sumOf { it.durationMs })}", color = Slate300, fontSize = 13.sp)
        }
        if (result.hadDataGap) {
            Text(
                "W trakcie serii zabrakło danych z modułu. Prędkość ruchów z tego czasu nie została zmierzona, a liczba powtórzeń może być niepełna.",
                color = Red400,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun PreparationContent(state: TrainingUiState, actions: TrainingActions) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (state.stage == TrainingStage.COUNTDOWN) {
            Text("${state.countdownSeconds ?: ""}", color = Cyan400, fontSize = 96.sp, fontWeight = FontWeight.Black)
            Text("Przygotuj się – sztanga na podłodze", color = Slate200, fontSize = 16.sp, textAlign = TextAlign.Center)
        } else {
            CircularProgressIndicator(color = Cyan400, modifier = Modifier.size(56.dp))
            Text("Kalibracja – nie ruszaj sztangą", color = Slate200, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        OutlinedButton(onClick = actions.onCancelPreparation) { Text("Anuluj") }
    }
}

@Composable
private fun SetContent(state: TrainingUiState, actions: TrainingActions) {
    val live = state.live
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(TICK_MS)
        }
    }
    val startedAt = live.setStartedAtMs ?: now
    val missingMs = live.dataMissingSinceMs?.let { now - it }
    if (missingMs != null && missingMs >= CONNECTION_LOST_MS) {
        ConnectionLostContent(state, actions)
        return
    }
    if (missingMs != null) {
        AppPanel(borderColor = Red400, contentSpacing = 4.dp) {
            Text("Brak danych z modułu od ${missingMs / 1_000} s", color = Red400, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("Ruchy z tego czasu nie zostaną zmierzone.", color = Slate300, fontSize = 12.sp)
            if (state.isModuleDisconnected) TextButton(onClick = actions.onReconnect) { Text("Połącz ponownie", color = Cyan400) }
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("POWTÓRZENIA", color = Slate400, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Text(
            live.repetitionCount.toString() + (state.nextPlannedSet?.reps?.let { " / $it" } ?: ""),
            color = Cyan400,
            fontSize = 88.sp,
            fontWeight = FontWeight.Black,
        )
        Text("${phaseLabel(live.phase)} · ${formatClock(now - startedAt)}", color = Slate300, fontSize = 14.sp)
    }
    AppPanel(contentSpacing = 6.dp) {
        PanelTitle("Prędkość sztangi", if (live.isMotionReliable) "w górę dodatnia" else "pomiar niepewny – zatrzymaj sztangę na chwilę")
        Text("${formatVelocity(live.velocityMetersPerSecond)} m/s", color = Slate200, fontSize = 32.sp, fontWeight = FontWeight.Black)
        live.repetitions.lastOrNull { it.meanConcentricVelocityMetersPerSecond != null }?.let { last ->
            Text("Powtórzenie ${last.number}: średnio ${formatVelocity(last.meanConcentricVelocityMetersPerSecond!!)} m/s", color = Slate300, fontSize = 13.sp)
        }
    }
    if (state.settings.pauseTracking) PausePanel(state, now)
    Button(onClick = actions.onFinishSet, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Zakończ serię", fontWeight = FontWeight.Bold) }
    TextButton(onClick = actions.onDiscardSet, modifier = Modifier.fillMaxWidth()) { Text("Odrzuć serię", color = Slate400) }
}

@Composable
private fun ConnectionLostContent(state: TrainingUiState, actions: TrainingActions) {
    AppPanel(borderColor = Red400, contentSpacing = 10.dp) {
        PanelTitle(
            "Połączenie z modułem zostało zerwane",
            "Przepraszamy – moduł przestał wysyłać dane. Sprawdź, czy jest włączony i w zasięgu telefonu.",
        )
        if (state.isModuleDisconnected) {
            Button(onClick = actions.onReconnect, modifier = Modifier.fillMaxWidth()) { Text("Połącz ponownie") }
        } else {
            Text("Czekam na dane z modułu. Gdy wrócą, seria będzie trwała dalej.", color = Slate300, fontSize = 13.sp)
        }
        OutlinedButton(onClick = actions.onFinishSet, modifier = Modifier.fillMaxWidth()) { Text("Zakończ serię i zapisz dotychczasowe dane") }
        TextButton(onClick = actions.onDiscardSet, modifier = Modifier.fillMaxWidth()) { Text("Odrzuć serię", color = Slate400) }
    }
}

@Composable
private fun PausePanel(state: TrainingUiState, now: Long) {
    val live = state.live
    val currentMs = live.currentBottomPauseStartOffsetMs?.let { offset -> now - (live.setStartedAtMs ?: now) - offset }
    val exceeded = currentMs != null && currentMs >= state.settings.pauseThresholdMillis
    AppPanel(borderColor = if (exceeded) Red400 else Slate800, contentSpacing = 6.dp) {
        PanelTitle("Pauza na dole", "Próg ${formatPause(state.settings.pauseThresholdMillis.toLong())}")
        Text(
            currentMs?.let { formatPause(it.coerceAtLeast(0)) } ?: "—",
            color = if (exceeded) Red400 else Slate200,
            fontSize = 28.sp,
            fontWeight = FontWeight.Black,
        )
        if (live.bottomPauses.isNotEmpty()) {
            Text("Zakończone pauzy: ${live.bottomPauses.size}", color = Slate400, fontSize = 12.sp)
        }
    }
}

@Composable
private fun TrainingSoundEffects(state: TrainingUiState, sounds: TrainingSounds) {
    val settings = state.settings
    LaunchedEffect(state.countdownSeconds) {
        if (settings.preparationSounds && state.countdownSeconds != null) sounds.countdownTick()
    }
    LaunchedEffect(state.stage) {
        if (!settings.preparationSounds) return@LaunchedEffect
        when (state.stage) {
            TrainingStage.CALIBRATING -> sounds.calibrationStart()
            TrainingStage.IN_SET -> sounds.setStart()
            else -> Unit
        }
    }
    val pauseStart = state.live.currentBottomPauseStartOffsetMs
    val alerts = settings.pauseTracking && settings.pauseSoundAlert && state.stage == TrainingStage.IN_SET
    LaunchedEffect(pauseStart, alerts) {
        val setStart = state.live.setStartedAtMs
        if (!alerts || pauseStart == null || setStart == null) return@LaunchedEffect
        val remainingMs = setStart + pauseStart + settings.pauseThresholdMillis - System.currentTimeMillis()
        if (remainingMs > 0) delay(remainingMs)
        sounds.pauseThresholdReached()
    }
}

@Composable
private fun Progress(text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        CircularProgressIndicator(color = Cyan400)
        Text(text, color = Slate300, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

private fun phaseLabel(phase: MovementPhase): String = when (phase) {
    MovementPhase.OUTBOUND -> "W górę"
    MovementPhase.RETURN -> "W dół"
    MovementPhase.REST -> "Postój"
    MovementPhase.UNKNOWN -> "Oczekiwanie"
}

private const val TICK_MS = 200L
private const val CONNECTION_LOST_MS = 5_000L

@Preview
@Composable
private fun TrainingInSetPreview() {
    val repetitions = listOf(
        Repetition(1, 900, 3_100, 0.52, 0.81, 3.1),
        Repetition(2, 3_900, 6_000, 0.49, 0.77, 2.9),
    )
    ZpiandroidTheme {
        TrainingScreen(
            state = TrainingUiState(
                stage = TrainingStage.IN_SET,
                templateName = "Martwy ciąg",
                plan = TrainingPlan(sets = listOf(SetStep(reps = 5, weightKg = 100.0))),
                connectedDeviceIds = listOf("D4:8A:FC:12:3F:A1"),
                sessionDeviceId = "D4:8A:FC:12:3F:A1",
                live = DeadLiftSessionState(
                    setStartedAtMs = System.currentTimeMillis() - 7_000,
                    phase = MovementPhase.OUTBOUND,
                    repetitions = repetitions,
                    velocityMetersPerSecond = 0.64,
                    isMotionReliable = true,
                ),
            ),
            actions = TrainingActions(),
        )
    }
}

@Preview
@Composable
private fun TrainingReadyPreview() {
    ZpiandroidTheme {
        TrainingScreen(
            state = TrainingUiState(
                stage = TrainingStage.READY,
                templateName = "Martwy ciąg",
                plan = TrainingPlan(sets = List(3) { SetStep(reps = 5, weightKg = 100.0) }),
                nextSetNumber = 2,
                lastSet = DeadLiftSetResult(0, 25_000, listOf(Repetition(1, 900, 3_100, 0.52, 0.81, 3.1)), emptyList(), hadDataGap = false, velocity = null, acceleration = null),
            ),
            actions = TrainingActions(),
        )
    }
}
