package com.example.zpi_android.ui.exercise.session

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.LinearProgressIndicator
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
import com.example.zpi_android.domain.module.movement.PhaseEngineStatus
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.TraceRecord
import com.example.zpi_android.domain.module.symmetry.RepSymmetry
import com.example.zpi_android.ui.common.charts.ChartColors
import com.example.zpi_android.ui.exercise.mounting.MountingGuideDialog
import com.example.zpi_android.ui.exercise.summary.SetSummaryContent
import com.example.zpi_android.ui.exercise.summary.TestBadge
import com.example.zpi_android.ui.exercise.summary.repSymmetryText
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
import com.example.zpi_android.ui.exercise.formatVelocity
import com.example.zpi_android.ui.exercise.formatClock
import com.example.zpi_android.ui.exercise.formatPause
import com.example.zpi_android.ui.exercise.formatSeconds
import com.example.zpi_android.ui.exercise.labels
import com.example.zpi_android.ui.exercise.setsCountLabel
import com.example.zpi_android.ui.theme.*
import kotlin.math.abs
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Górna granica skali wskaźnika dynamiki (m/s²). */
private const val DYNAMICS_SCALE_MAX = 15f

/** Ekran treningu: kolejne serie z podglądem na żywo i podsumowaniem po każdej serii. */
@Composable
fun ExerciseSessionRoute(
    onClose: () -> Unit,
    /** Ćwiczenie zapisane – przejście do jego podsumowania. */
    onFinished: (exerciseId: String) -> Unit,
    viewModel: ExerciseSessionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.isClosed) {
        if (state.isClosed) onClose()
    }
    LaunchedEffect(state.finishedExerciseId) {
        state.finishedExerciseId?.let { id ->
            viewModel.onAction(ExerciseSessionAction.FinishedHandled)
            onFinished(id)
        }
    }
    ExerciseSessionScreen(state = state, onAction = viewModel::onAction)
}

/** Widok treningu dla gotowego [ExerciseSessionUiState]. */
@Composable
fun ExerciseSessionScreen(
    state: ExerciseSessionUiState,
    onAction: (ExerciseSessionAction) -> Unit,
) {
    var showExitDialog by remember { mutableStateOf(false) }

    // Potwierdzenie potrzebne tylko wtedy, gdy jest co stracić: trwa seria albo są już wyniki.
    val needsExitConfirmation = state.phase == SessionPhase.IN_SET || state.phase == SessionPhase.PREPARING || state.results.isNotEmpty()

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
                        SessionPhase.SET_SUMMARY -> "Seria ${state.results.size} z ${state.totalSets} · podsumowanie"
                        SessionPhase.IN_SET -> "Seria ${state.currentSetNumber} z ${state.totalSets} · w trakcie"
                        SessionPhase.PREPARING -> "Seria ${state.currentSetNumber} z ${state.totalSets} · przygotowanie"
                        else -> "Seria ${state.currentSetNumber} z ${state.totalSets}"
                    },
                )
                SetProgressBar(
                    total = state.totalSets,
                    completed = state.results.size,
                    inSet = state.phase == SessionPhase.IN_SET || state.phase == SessionPhase.PREPARING,
                )

                state.message?.let { message ->
                    MessageBanner(message, onDismiss = { onAction(ExerciseSessionAction.DismissMessage) })
                }

                when (state.phase) {
                    SessionPhase.READY -> ReadyContent(state, onStartSet = { onAction(ExerciseSessionAction.StartSet) })
                    SessionPhase.PREPARING -> PreparationContent(
                        preparation = state.preparation ?: PreparationUi(),
                        onSkipCountdown = { onAction(ExerciseSessionAction.SkipCountdown) },
                        onCancel = { onAction(ExerciseSessionAction.CancelPreparation) },
                    )
                    SessionPhase.IN_SET -> LiveContent(
                        state,
                        onEndSet = { onAction(ExerciseSessionAction.EndSet) },
                        onKeepWaiting = { onAction(ExerciseSessionAction.KeepWaitingForSensor) },
                    )
                    SessionPhase.SET_SUMMARY -> SetSummaryPhaseContent(state, onAction)
                    else -> Unit
                }

                // Po ostatniej serii główny przycisk i tak zapisuje ćwiczenie – drugi „Zakończ” byłby zbędny.
                if (!(state.phase == SessionPhase.SET_SUMMARY && !state.hasMoreSets)) {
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

    // Instrukcja montażu przed pierwszą serią ćwiczenia z jednym modułem (do „Nie pokazuj więcej”).
    if (state.showMountingGuide && state.phase == SessionPhase.READY) {
        MountingGuideDialog(onConfirm = { dontShowAgain -> onAction(ExerciseSessionAction.DismissMountingGuide(dontShowAgain)) })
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
}

/**
 * Przygotowanie serii: odliczanie (czas na wyjęcie sztangi), potem kalibracja w bezruchu.
 * W trakcie kalibracji pole miga na żółto – podobnie jak stoper po przekroczeniu progu pauzy (tam na czerwono).
 */
@Composable
private fun PreparationContent(preparation: PreparationUi, onSkipCountdown: () -> Unit, onCancel: () -> Unit) {
    when (preparation.stage) {
        SetPreparation.Stage.COUNTDOWN -> AppPanel(contentSpacing = 10.dp) {
            PanelTitle("Przygotuj się", "Wyjmij i ustaw sztangę. Potem chwila bezruchu na kalibrację.")
            val seconds = ((preparation.countdownRemainingMs + 999) / 1_000).toInt()
            Text(
                "$seconds",
                color = Cyan400,
                fontSize = 72.sp,
                lineHeight = 76.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Button(onClick = onSkipCountdown, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Pomiń odliczanie", fontWeight = FontWeight.Bold)
            }
        }

        else -> AppPanel(borderColor = CalibrationYellow, contentSpacing = 10.dp) {
            PanelTitle("Kalibracja", "Stań nieruchomo ze sztangą – ok. ${preparation.calibrationMillis / 1_000} s")
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                BlinkingText("Stój nieruchomo", CalibrationYellow, 30.sp)
            }
            LinearProgressIndicator(
                progress = { preparation.calibrationProgress },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = CalibrationYellow,
                trackColor = Slate800,
            )
            Text(
                when {
                    preparation.waitingForData -> "Czekam na dane z modułu…"
                    preparation.restarts > 0 -> "Wykryto ruch – kalibracja od nowa"
                    else -> "Seria zacznie się sama po sygnale"
                },
                color = if (preparation.restarts > 0 || preparation.waitingForData) CalibrationYellow else Slate400,
                fontSize = 13.sp,
            )
        }
    }
    TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
        Text("Anuluj serię", color = Slate300)
    }
}

/** Kolor kalibracji – żółty, odróżnia „stój” od czerwonego alarmu pauzy. */
private val CalibrationYellow = Color(0xFFFACC15)

/** Informacja o modułach: ile połączonych i których wymaganych brakuje. */
@Composable
private fun DeviceStatus(state: ExerciseSessionUiState) {
    val connected = state.connectedDeviceIds.size
    Text(
        if (connected == 0) "Brak połączonych modułów pomiarowych" else "Połączone moduły: $connected",
        color = if (connected == 0) Red400 else Slate400,
        fontSize = 12.sp,
    )
    state.sideAssignment?.let { sides ->
        val left = sides.leftDeviceId in state.connectedDeviceIds
        val right = sides.rightDeviceId in state.connectedDeviceIds
        Text(
            "Lewe: ${shortDeviceId(sides.leftDeviceId)}${if (left) "" else " (rozłączone)"} · " +
                "Prawe: ${shortDeviceId(sides.rightDeviceId)}${if (right) "" else " (rozłączone)"}",
            color = if (left && right) Slate400 else Red400,
            fontSize = 12.sp,
        )
    }
    if (state.usesSimulatedDevices) {
        Text(
            "Tryb testowy: dane z symulowanych modułów, nie z czujników.",
            color = SimulationAccent,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
    if (state.missingDeviceNames.isNotEmpty()) {
        Text(
            "Niepołączone moduły wymagane przez szablon: ${state.missingDeviceNames.joinToString()}",
            color = Red400,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
    }
}

/** „SIM-01” albo końcówka adresu MAC („…3F:A1”). */
private fun shortDeviceId(id: String): String =
    if (id.startsWith("SIM-")) id else id.split(':').takeLast(2).joinToString(":", prefix = "…")

/** Ten sam akcent co na ekranie urządzeń – symulacja ma się wyraźnie odróżniać od pomiaru. */
private val SimulationAccent = Color(0xFFFBBF24)
/** Przerwa w połączeniu, gdy pomiar trwa z pozostałego modułu. */
private val ConnectionWarning = Color(0xFFFBBF24)
/** Połączenie przywrócone (ta sama zieleń co „połączony” na ekranie urządzeń). */
private val ConnectionRestored = Color(0xFF34D399)

// ---------------------------------------------------------------------------------------------
// Etap IN_SET – podgląd na żywo; widoczne kafelki zależą od ustawień szablonu
// ---------------------------------------------------------------------------------------------

/**
 * Czy silnik faz liczy powtórzenia i pauzy. Gdy nie działa – czerwony napis, bo licznik stoi.
 */
@Composable
private fun MovementEngineLabel(status: PhaseEngineStatus) {
    when (status) {
        PhaseEngineStatus.ACTIVE -> Text("Silnik faz ruchu (model martwego ciągu)", color = Slate500, fontSize = 11.sp)
        PhaseEngineStatus.UNAVAILABLE ->
            Text("Silnik faz niedostępny – powtórzenia i pauzy nie są liczone", color = Red400, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        // Kalibracja kończy się ułamek sekundy po starcie serii – bez napisu, żeby nie mignął.
        PhaseEngineStatus.CALIBRATING -> Unit
    }
}

@Composable
private fun LiveContent(state: ExerciseSessionUiState, onEndSet: () -> Unit, onKeepWaiting: () -> Unit) {
    val live = state.live
    val settings = state.settings

    ConnectionBanner(live.connection, onKeepWaiting = onKeepWaiting, onEndSet = onEndSet)
    if (state.usesSimulatedDevices) {
        Text("TRYB TESTOWY · dane symulowane", color = SimulationAccent, fontSize = 11.sp, fontWeight = FontWeight.Black)
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Plan: ${(state.currentPlan ?: SetStep()).describe()}", color = Slate400, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text("Czas serii ${formatClock(live.setElapsedMs)}", color = Slate300, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }

    if (settings.symmetryTracking && state.sideAssignment == null) {
        Text("Brak przypisania stron – pomiar symetrii w tej serii jest wyłączony.", color = Red400, fontSize = 12.sp)
    }
    live.movementEngine?.let { MovementEngineLabel(it) }

    // Prędkość pionowa sztangi – główny wskaźnik (także w trybie symetrii, nad panelem stron).
    if (settings.movementDynamics) VelocityPanel(live)
    if (state.isSymmetryMode) {
        // Tryb symetrii: słupki „Lewe / Prawe” (przyspieszenie osobno dla stron) i poziomica.
        SymmetryLivePanel(live)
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

/**
 * Prędkość pionowa na żywo: wskaźnik pokazuje wartość bezwzględną, a strzałka kierunek.
 * Na starcie serii (i po przerwie) moduł kalibruje się w bezruchu – wtedy prosimy o nieruchome trzymanie.
 */
@Composable
private fun VelocityPanel(live: LiveSetUiState) {
    AppPanel {
        PanelTitle("Prędkość", "Prędkość pionowa sztangi")
        when (live.velocityStatus) {
            VelocityStatusUi.CALIBRATING -> Text(
                "Trzymaj sztangę nieruchomo – kalibracja czujnika…",
                color = ConnectionWarning,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            VelocityStatusUi.UNRELIABLE -> Text(
                "Pomiar prędkości niepewny – zatrzymaj sztangę na chwilę, aby go wznowić.",
                color = Red400,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            VelocityStatusUi.MEASURING -> Unit
        }
        SpeedGauge(
            value = abs(live.velocity),
            maxValue = VELOCITY_SCALE_MAX,
            unit = "m/s",
            peakValue = live.peakVelocity,
            valueFormatter = ::formatVelocity,
            modifier = Modifier.fillMaxWidth(0.9f).align(Alignment.CenterHorizontally),
        )
        val direction = when {
            live.velocityStatus != VelocityStatusUi.MEASURING || abs(live.velocity) < DIRECTION_MIN_VELOCITY -> "—"
            live.velocity > 0f -> "↑ w górę"
            else -> "↓ w dół"
        }
        Text(
            "$direction · maks. w serii: ${formatVelocity(live.peakVelocity)} m/s",
            color = Slate400,
            fontSize = 12.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/** Skala wskaźnika prędkości – martwy ciąg i przysiad rzadko przekraczają 1,5 m/s. */
private const val VELOCITY_SCALE_MAX = 2f
/** Poniżej tej prędkości nie pokazujemy kierunku (szum, bezruch). */
private const val DIRECTION_MIN_VELOCITY = 0.05f

/**
 * Stan połączenia w trakcie serii (patrz ConnectionWatchdog):
 * - ponowne łączenie z odliczaniem (zegar serii biegnie dalej),
 * - pomiar trwa z pozostałych modułów (np. symetria z jednym modułem),
 * - po upływie okna, gdy nic nie mierzy – wybór: czekać dalej / zakończyć serię,
 * - krótkie potwierdzenie powrotu połączenia.
 */
@Composable
private fun ConnectionBanner(connection: LiveConnectionUi, onKeepWaiting: () -> Unit, onEndSet: () -> Unit) {
    if (connection.lostDevices.isEmpty()) {
        if (connection.justRestored) {
            AppPanel(borderColor = ConnectionRestored.copy(alpha = 0.7f), contentSpacing = 4.dp) {
                Text("Połączenie przywrócone", color = ConnectionRestored, fontWeight = FontWeight.Bold)
                Text("Pomiar trwa dalej.", color = Slate400, fontSize = 12.sp)
            }
        }
        return
    }
    val names = connection.lostDevices.joinToString { it.label }
    AppPanel(borderColor = if (connection.measuringContinues) ConnectionWarning else Red400, contentSpacing = 6.dp) {
        when {
            connection.awaitingDecision -> {
                Text("Moduł nie wrócił", color = Red400, fontWeight = FontWeight.Bold)
                Text(
                    "Brak połączenia: $names. Seria nie jest mierzona. Możesz poczekać dłużej albo zakończyć serię – " +
                        "zapisze się to, co zmierzono do tej pory.",
                    color = Slate400,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onKeepWaiting, modifier = Modifier.weight(1f)) { Text("Czekaj dalej", color = Slate200) }
                    Button(onClick = onEndSet, modifier = Modifier.weight(1f)) { Text("Zakończ serię", fontWeight = FontWeight.Bold) }
                }
            }
            connection.measuringContinues -> {
                Text("Utracono połączenie: $names", color = ConnectionWarning, fontWeight = FontWeight.Bold)
                Text(
                    buildString {
                        append("Pomiar trwa z pozostałego modułu")
                        if (connection.symmetryPaused) append(", symetria wstrzymana do powrotu obu stron")
                        append(". ")
                        append(reconnectText(connection.lostDevices))
                    },
                    color = Slate400,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
            else -> {
                Text("Utracono połączenie: $names", color = Red400, fontWeight = FontWeight.Bold)
                Text(
                    "Seria trwa, ale bez pomiaru. ${reconnectText(connection.lostDevices)}",
                    color = Slate400,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}

private fun reconnectText(lost: List<LostDeviceUi>): String {
    val waiting = lost.filterNot { it.gaveUp }
    return if (waiting.isEmpty()) "Próbuję połączyć ponownie w tle." else "Łączę ponownie… ${waiting.maxOf { it.remainingSeconds }} s"
}

// ---------------------------------------------------------------------------------------------
// Etap SET_SUMMARY – podsumowanie właśnie zakończonej serii
// ---------------------------------------------------------------------------------------------

@Composable
private fun SetSummaryPhaseContent(state: ExerciseSessionUiState, onAction: (ExerciseSessionAction) -> Unit) {
    val last = state.lastResult ?: return
    SetSummaryContent(
        record = last,
        settings = state.settings,
        editable = true,
        onCorrect = { reps, weight -> onAction(ExerciseSessionAction.CorrectSet(last.setNumber, reps, weight)) },
        charts = state.charts.forSet(last.setNumber),
    )
    if (state.hasMoreSets) {
        AppPanel(contentSpacing = 10.dp) {
            PanelTitle("Następna: seria ${state.currentSetNumber} z ${state.totalSets}", "Plan: ${(state.currentPlan ?: SetStep()).describe()}")
            DeviceStatus(state)
            Button(
                onClick = { onAction(ExerciseSessionAction.StartSet) },
                enabled = state.canStartSet && !state.isFinishing,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text("Rozpocznij kolejną serię", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
    } else {
        Button(
            onClick = { onAction(ExerciseSessionAction.FinishExercise) },
            enabled = !state.isFinishing,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            if (state.isFinishing) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Text("Przejdź do podsumowania ćwiczenia", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Tryb symetrii na żywo: dwa słupki + poziomica
// ---------------------------------------------------------------------------------------------

/** Kolory stron – te same co na ekranie przygotowania i na wykresach. */
private val LeftColor = ChartColors.Left
private val RightColor = ChartColors.Right

/**
 * Słupki pokazują aktualne przyspieszenie ruchu każdego modułu: |‖a‖ − g| w m/s² (bez grawitacji),
 * na wspólnej skali 0–[DYNAMICS_SCALE_MAX] – ta sama definicja co speedometer, więc wartości są porównywalne.
 * Poziomica pokazuje wynik ostatniego ZAKOŃCZONEGO powtórzenia i trzyma go do następnego.
 */
@Composable
private fun SymmetryLivePanel(live: LiveSetUiState) {
    AppPanel {
        PanelTitle("Lewa i prawa strona", "Bieżące przyspieszenie ruchu (bez grawitacji)")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)) {
            AccelerationBar("Lewe", live.leftAcceleration, live.peakLeft, LeftColor, Modifier.weight(1f))
            AccelerationBar("Prawe", live.rightAcceleration, live.peakRight, RightColor, Modifier.weight(1f))
        }
        SymmetryLevel(live)
    }
}

@Composable
private fun AccelerationBar(label: String, value: Float, peak: Float, color: Color, modifier: Modifier = Modifier) {
    // Animacja wygładza skoki między odświeżeniami modułu (~60 Hz) i nie blokuje wątku UI.
    val fraction by animateFloatAsState((value / DYNAMICS_SCALE_MAX).coerceIn(0f, 1f), animationSpec = tween(120), label = "bar$label")
    val peakFraction = (peak / DYNAMICS_SCALE_MAX).coerceIn(0f, 1f)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${formatAcceleration(value)} m/s²", color = Slate200, fontSize = 18.sp, fontWeight = FontWeight.Black)
        Box(
            Modifier
                .height(BAR_HEIGHT)
                .fillMaxWidth(0.55f)
                .clip(RoundedCornerShape(10.dp))
                .background(Slate800),
        ) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(fraction).background(color))
            // Kreska maksimum w serii.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = BAR_HEIGHT * peakFraction)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Slate200.copy(alpha = if (peak > 0f) 0.7f else 0f)),
            )
        }
        Text(label, color = color, fontWeight = FontWeight.Bold)
        Text("maks. ${formatAcceleration(peak)}", color = Slate500, fontSize = 11.sp)
    }
}

/** Poziomica: środek = symetrycznie, bąbel w stronę przeważającej strony. 100 − [LEVEL_RANGE_PERCENT] % i gorzej = skraj. */
@Composable
private fun SymmetryLevel(live: LiveSetUiState) {
    val last = live.lastRepSymmetry
    val direction = when (last?.dominantSide) {
        BodySide.LEFT -> -1f
        BodySide.RIGHT -> 1f
        null -> 0f
    }
    val deviation = last?.let { ((100 - it.symmetryPercent) / LEVEL_RANGE_PERCENT).coerceIn(0f, 1f) } ?: 0f
    val target = direction * deviation
    val offset by animateFloatAsState(target, animationSpec = tween(400), label = "levelBubble")

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Symetria ostatniego powtórzenia", color = Slate400, fontSize = 12.sp)
            if (live.symmetryIsTest) TestBadge("WYNIK TESTOWY")
        }
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Slate950)
                .border(1.dp, Slate800, RoundedCornerShape(18.dp)),
        ) {
            val travel = (maxWidth - BUBBLE_SIZE) / 2
            Text("L", color = LeftColor, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp))
            Text("P", color = RightColor, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp))
            Box(Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(Slate500))
            Box(
                Modifier
                    .align(Alignment.Center)
                    .offset(x = travel * offset)
                    .size(BUBBLE_SIZE)
                    .clip(CircleShape)
                    .background(if (last == null) Slate800 else Cyan400.copy(alpha = 0.85f)),
            )
        }
        Text(
            when {
                live.connection.symmetryPaused -> "Symetria wstrzymana – brak danych z jednej strony"
                last != null -> repSymmetryText(last.symmetryPercent, last.dominantSide) + " · powt. ${last.repNumber}"
                else -> "Czekam na pierwsze zakończone powtórzenie…"
            },
            color = if (last == null) Slate500 else Slate200,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

private val BAR_HEIGHT = 170.dp
private val BUBBLE_SIZE = 26.dp
/** Odchylenie od 100 %, przy którym bąbel dochodzi do krawędzi (70 % i mniej = skraj). */
private const val LEVEL_RANGE_PERCENT = 30f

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
// Podglądy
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
    SetRecord(setNumber = 1, plannedReps = 8, plannedWeightKg = 60.0, detectedReps = 8, startedAtEpochMs = 0, durationMs = 41_000, pauses = emptyList(), peakAccelerationMs2 = 6.4f),
    SetRecord(setNumber = 2, plannedReps = 8, plannedWeightKg = 60.0, detectedReps = 7, correctedReps = 8, startedAtEpochMs = 0, durationMs = 44_500,
        pauses = listOf(PauseRecord(20_000, 3_200)), peakAccelerationMs2 = 5.9f,
        reps = (1..7).map { RepRecord(it, it * 2_400L, it * 2_400L + 2_000, 6f - it * 0.2f) },
        trace = TraceRecord(100, combined = List(300) { (kotlin.math.abs(kotlin.math.sin(it / 6.0)) * 5).toFloat() })),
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

@Preview(name = "Odliczanie przed serią", showBackground = true, backgroundColor = 0xFF020617, heightDp = 900)
@Composable
private fun PreparationCountdownPreview() {
    ZpiandroidTheme {
        ExerciseSessionScreen(
            state = ExerciseSessionUiState(
                phase = SessionPhase.PREPARING,
                template = previewTemplate,
                plan = previewPlan,
                connectedDeviceIds = setOf("SIM-IMU-1"),
                preparation = PreparationUi(stage = SetPreparation.Stage.COUNTDOWN, countdownRemainingMs = 7_400),
            ),
            onAction = {},
        )
    }
}

@Preview(name = "Kalibracja", showBackground = true, backgroundColor = 0xFF020617, heightDp = 900)
@Composable
private fun PreparationCalibrationPreview() {
    ZpiandroidTheme {
        ExerciseSessionScreen(
            state = ExerciseSessionUiState(
                phase = SessionPhase.PREPARING,
                template = previewTemplate,
                plan = previewPlan,
                connectedDeviceIds = setOf("SIM-IMU-1"),
                preparation = PreparationUi(stage = SetPreparation.Stage.CALIBRATION, calibrationProgress = 0.6f, restarts = 1),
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

@Preview(name = "Podsumowanie serii", showBackground = true, backgroundColor = 0xFF020617, heightDp = 1500)
@Composable
private fun SetSummaryPhasePreview() {
    ZpiandroidTheme {
        ExerciseSessionScreen(
            state = ExerciseSessionUiState(
                phase = SessionPhase.SET_SUMMARY,
                template = previewTemplate,
                plan = previewPlan,
                currentSetIndex = 2,
                results = previewResults,
                connectedDeviceIds = setOf("SIM-IMU-1"),
            ),
            onAction = {},
        )
    }
}

@Preview(name = "Seria w trybie symetrii", showBackground = true, backgroundColor = 0xFF020617, heightDp = 1100)
@Composable
private fun SymmetryLivePreview() {
    ZpiandroidTheme {
        ExerciseSessionScreen(
            state = ExerciseSessionUiState(
                phase = SessionPhase.IN_SET,
                template = previewTemplate,
                plan = previewPlan.copy(settings = previewPlan.settings.copy(symmetryTracking = true)),
                sideAssignment = SideAssignment("SIM-01", "SIM-02", SideAssignment.Method.SIMULATED_BUTTON),
                connectedDeviceIds = setOf("SIM-01", "SIM-02"),
                live = LiveSetUiState(
                    setElapsedMs = 18_000, repCount = 4, leftAcceleration = 3.8f, rightAcceleration = 4.6f, peakLeft = 4.9f, peakRight = 5.6f,
                    lastRepSymmetry = RepSymmetry(4, 86, BodySide.RIGHT), symmetryIsTest = true,
                ),
            ),
            onAction = {},
        )
    }
}
