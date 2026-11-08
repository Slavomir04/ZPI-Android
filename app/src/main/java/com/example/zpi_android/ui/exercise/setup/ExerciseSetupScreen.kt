package com.example.zpi_android.ui.exercise.setup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Red400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate300
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate950

/** Akcent trybu testowego – ten sam co na ekranie urządzeń. */
private val SimulationAccent = Color(0xFFFBBF24)
/** Kolor prawej strony – ten sam co na wykresach i słupkach „Lewe / Prawe” (lewe = cyjan). */
private val RightSideColor = Color(0xFFA78BFA)

/** Przygotowanie ćwiczenia: z symetrią – dwa moduły, montaż i strony; bez symetrii – wybór modułu pomiarowego. */
@Composable
fun ExerciseSetupRoute(
    onBack: () -> Unit,
    onOpenDevices: () -> Unit,
    onStartExercise: (StartRequest) -> Unit,
    viewModel: ExerciseSetupViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Nawigacja jako reakcja na stan – ViewModel nie zna NavControllera.
    LaunchedEffect(state.startRequest) {
        state.startRequest?.let { request ->
            viewModel.onAction(ExerciseSetupAction.StartHandled)
            onStartExercise(request)
        }
    }
    ExerciseSetupScreen(state, viewModel::onAction, onBack, onOpenDevices)
}

/** Widok przygotowania dla gotowego [ExerciseSetupUiState]. */
@Composable
fun ExerciseSetupScreen(
    state: ExerciseSetupUiState,
    onAction: (ExerciseSetupAction) -> Unit,
    onBack: () -> Unit,
    onOpenDevices: () -> Unit,
) {
    Scaffold(containerColor = Slate950, topBar = { BackTopBar(onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (state.step) {
                SetupStep.LOADING -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Cyan400)
                }
                SetupStep.NOT_FOUND -> AppPanel { EmptyState("Nie znaleziono szablonu", "Szablon mógł zostać usunięty.") }
                SetupStep.NEEDS_DEVICES -> NeedsDevicesContent(state, onOpenDevices)
                SetupStep.MOUNTING -> MountingContent(state, onAction)
                SetupStep.CHOOSE_DEVICE -> ChooseDeviceContent(state, onAction)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Za mało aktywnych modułów
// ---------------------------------------------------------------------------------------------

@Composable
private fun NeedsDevicesContent(state: ExerciseSetupUiState, onOpenDevices: () -> Unit) {
    ScreenHeader(state.templateName, if (state.isSymmetry) "Ćwiczenie z pomiarem symetrii" else "Ćwiczenie z jednym modułem")
    AppPanel(borderColor = Red400.copy(alpha = 0.6f)) {
        Text(
            if (state.isSymmetry) {
                "To ćwiczenie wymaga dwóch aktywnych urządzeń GIMU. Połącz drugie urządzenie, aby rozpocząć pomiar symetrii."
            } else {
                "To ćwiczenie wymaga aktywnego urządzenia GIMU. Połącz moduł pomiarowy, aby rozpocząć."
            },
            color = Slate200,
            fontSize = 15.sp,
            lineHeight = 21.sp,
        )
        Text("Aktywne urządzenia: ${state.activeDevices.size} z ${state.requiredDevices}", color = Slate400, fontSize = 13.sp)
        state.activeDevices.forEach { device ->
            Text("• ${device.name} (${device.shortId})", color = Slate300, fontSize = 13.sp)
        }
        Button(onClick = onOpenDevices, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Przejdź do urządzeń", fontWeight = FontWeight.Bold)
        }
        Text(
            "Po połączeniu wróć strzałką – ten ekran sam przejdzie do przygotowania ćwiczenia.",
            color = Slate500,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Instrukcja montażu i wskazanie prawego modułu
// ---------------------------------------------------------------------------------------------

@Composable
private fun MountingContent(state: ExerciseSetupUiState, onAction: (ExerciseSetupAction) -> Unit) {
    ScreenHeader("Przygotowanie urządzeń GIMU", state.templateName)

    // Ramka zastępcza w miejscu zdjęcia poprawnego montażu.
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Slate800.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                .border(1.dp, Slate800, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("Zdjęcie montażu\n(do uzupełnienia)", color = Slate500, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        Text("Przykład poprawnego montażu urządzeń", color = Slate400, fontSize = 12.sp)
    }

    AppPanel(contentSpacing = 10.dp) {
        PanelTitle("Instrukcja")
        MOUNTING_STEPS.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(color = Cyan400.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp)) {
                    Text("${index + 1}", Modifier.padding(horizontal = 9.dp, vertical = 3.dp), color = Cyan400, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Text(step, color = Slate200, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
            }
        }
    }

    IdentificationPanel(state, onAction)

    Button(
        onClick = { onAction(ExerciseSetupAction.Start) },
        enabled = state.canStart,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(if (state.canStart) "Rozpocznij ćwiczenie" else "Wskaż prawe urządzenie, aby rozpocząć", fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun IdentificationPanel(state: ExerciseSetupUiState, onAction: (ExerciseSetupAction) -> Unit) {
    val assignment = state.assignment
    AppPanel(borderColor = if (assignment != null) Cyan400.copy(alpha = 0.6f) else Slate800, contentSpacing = 12.dp) {
        if (assignment == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Cyan400, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Oczekiwanie na wskazanie prawego urządzenia...", color = Slate200, fontWeight = FontWeight.SemiBold)
            }
            if (state.buttonUnavailable) {
                Text(
                    "Moduły nie zgłaszają jeszcze naciśnięcia przycisku (wymaga aktualizacji firmware). " +
                        "Wskaż ręcznie moduł znajdujący się po Twojej prawej stronie.",
                    color = Slate400,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            } else {
                Text("Możesz też wskazać prawy moduł ręcznie.", color = Slate500, fontSize = 12.sp)
            }
        } else {
            PanelTitle("Urządzenia przypisane", methodLabel(assignment.method))
        }

        state.activeDevices.forEach { device -> DeviceSideCard(device, state, onAction) }

        if (assignment != null) {
            HorizontalDivider(color = Slate800)
            TextButton(onClick = { onAction(ExerciseSetupAction.SwapSides) }, modifier = Modifier.align(Alignment.End)) {
                Text("Zamień strony", color = Cyan400)
            }
        }
    }
}

@Composable
private fun DeviceSideCard(device: SetupDeviceUi, state: ExerciseSetupUiState, onAction: (ExerciseSetupAction) -> Unit) {
    val sideColor = when (device.side) {
        BodySide.LEFT -> Cyan400
        BodySide.RIGHT -> RightSideColor
        null -> Slate800
    }
    Card(colors = CardDefaults.cardColors(containerColor = Slate950), border = BorderStroke(1.dp, sideColor), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(device.name, color = Slate200, fontWeight = FontWeight.SemiBold)
                        if (device.isSimulated) TestBadge()
                    }
                    Text(device.shortId, color = Slate500, fontSize = 11.sp)
                }
                device.side?.let { side ->
                    Surface(color = sideColor.copy(alpha = 0.15f), shape = RoundedCornerShape(8.dp)) {
                        Text(
                            if (side == BodySide.LEFT) "LEWE" else "PRAWE",
                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            color = sideColor,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
            if (device.side != BodySide.RIGHT) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onAction(ExerciseSetupAction.AssignRight(device.id)) }) {
                        Text("To jest prawe", fontSize = 13.sp)
                    }
                    if (state.canSimulateButton && device.isSimulated) {
                        OutlinedButton(
                            onClick = { onAction(ExerciseSetupAction.SimulateButtonPress(device.id)) },
                            border = BorderStroke(1.dp, SimulationAccent.copy(alpha = 0.6f)),
                        ) {
                            Text("Symuluj przycisk", color = SimulationAccent, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TestBadge() {
    Surface(color = SimulationAccent.copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp)) {
        Text("SYMULACJA", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = SimulationAccent, fontSize = 9.sp, fontWeight = FontWeight.Black)
    }
}

private fun methodLabel(method: SideAssignment.Method): String = when (method) {
    SideAssignment.Method.DEVICE_BUTTON -> "Prawy moduł wskazany przyciskiem."
    SideAssignment.Method.SIMULATED_BUTTON -> "Prawy moduł wskazany symulowanym przyciskiem (tryb testowy)."
    SideAssignment.Method.MANUAL -> "Prawy moduł wskazany ręcznie."
    SideAssignment.Method.SHAKE -> "Prawy moduł wskazany potrząśnięciem."
}

// ---------------------------------------------------------------------------------------------
// Bez symetrii: wybór modułu pomiarowego, gdy połączonych jest kilka
// ---------------------------------------------------------------------------------------------

@Composable
private fun ChooseDeviceContent(state: ExerciseSetupUiState, onAction: (ExerciseSetupAction) -> Unit) {
    ScreenHeader("Wybierz moduł pomiarowy", state.templateName)

    val selected = state.activeDevices.firstOrNull { it.isMeasuring }
    AppPanel(borderColor = if (selected != null) Cyan400.copy(alpha = 0.6f) else Slate800, contentSpacing = 12.dp) {
        if (selected == null) {
            Text(
                "Połączonych jest ${state.activeDevices.size} modułów, a to ćwiczenie mierzy jeden. " +
                    "Wskaż moduł zamocowany na sztandze lub maszynie.",
                color = Slate200,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            Text(
                if (state.hasRealDevice) "Dotknij karty modułu albo energicznie potrząśnij modułem, którego chcesz użyć."
                else "Dotknij karty modułu.",
                color = Slate400,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        } else {
            PanelTitle("Moduł pomiarowy: ${selected.name}", measuringMethodLabel(state.measuringMethod))
        }

        state.activeDevices.forEach { device -> MeasuringDeviceCard(device, state, onAction) }
    }

    Button(
        onClick = { onAction(ExerciseSetupAction.Start) },
        enabled = state.canStart,
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Text(if (state.canStart) "Rozpocznij ćwiczenie" else "Wybierz moduł, aby rozpocząć", fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun MeasuringDeviceCard(device: SetupDeviceUi, state: ExerciseSetupUiState, onAction: (ExerciseSetupAction) -> Unit) {
    val borderColor = if (device.isMeasuring) Cyan400 else Slate800
    Card(
        onClick = { onAction(ExerciseSetupAction.SelectMeasuringDevice(device.id)) },
        colors = CardDefaults.cardColors(containerColor = Slate950),
        border = BorderStroke(if (device.isMeasuring) 2.dp else 1.dp, borderColor),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(device.name, color = Slate200, fontWeight = FontWeight.SemiBold)
                        if (device.isSimulated) TestBadge()
                    }
                    Text(device.shortId, color = Slate500, fontSize = 11.sp)
                }
                if (device.isMeasuring) {
                    Surface(color = Cyan400.copy(alpha = 0.15f), shape = RoundedCornerShape(8.dp)) {
                        Text(
                            "POMIAR",
                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            color = Cyan400,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
            if (state.canSimulateButton && device.isSimulated && !device.isMeasuring) {
                OutlinedButton(
                    onClick = { onAction(ExerciseSetupAction.SimulateButtonPress(device.id)) },
                    border = BorderStroke(1.dp, SimulationAccent.copy(alpha = 0.6f)),
                ) {
                    Text("Symuluj przycisk", color = SimulationAccent, fontSize = 13.sp)
                }
            }
        }
    }
}

private fun measuringMethodLabel(method: MeasuringSelectionMethod?): String = when (method) {
    MeasuringSelectionMethod.TAP, null -> "Wybrany ręcznie. Możesz wskazać inny."
    MeasuringSelectionMethod.SHAKE -> "Wybrany potrząśnięciem. Możesz wskazać inny."
    MeasuringSelectionMethod.SIMULATED_BUTTON -> "Wybrany symulowanym przyciskiem (tryb testowy)."
}

/** Treść instrukcji montażu modułów. */
private val MOUNTING_STEPS = listOf(
    "Zamocuj urządzenia po przeciwnych stronach sztangi lub maszyny, na elementach poruszających się razem z obciążeniem.",
    "Nie montuj ich na obrotowych końcówkach gryfu, łożyskach ani dodatkowych ruchomych przegubach.",
    "Zachowaj możliwie dużą odległość między urządzeniami, aby umożliwić dokładniejszy pomiar różnic ruchu.",
    "Stań w pozycji początkowej ćwiczenia i naciśnij przycisk funkcyjny na urządzeniu znajdującym się po Twojej prawej stronie.",
)

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 900)
@Composable
private fun ChooseDevicePreview() {
    ExerciseSetupScreen(
        state = ExerciseSetupUiState(
            step = SetupStep.CHOOSE_DEVICE,
            templateName = "Martwy ciąg",
            isSymmetry = false,
            requiredDevices = 1,
            activeDevices = listOf(
                SetupDeviceUi("D4:8A:FC:12:3F:A1", "czujnik", "…3F:A1", isSimulated = false, supportsButton = false, isMeasuring = true),
                SetupDeviceUi("SIM-01", "GIMU-SIM 01 (L)", "SIM-01", isSimulated = true, supportsButton = true),
            ),
            measuringDeviceId = "D4:8A:FC:12:3F:A1",
            measuringMethod = MeasuringSelectionMethod.SHAKE,
            canSimulateButton = true,
        ),
        onAction = {},
        onBack = {},
        onOpenDevices = {},
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 1200)
@Composable
private fun ExerciseSetupScreenPreview() {
    ExerciseSetupScreen(
        state = ExerciseSetupUiState(
            step = SetupStep.MOUNTING,
            templateName = "Wyciskanie na ławce",
            activeDevices = listOf(
                SetupDeviceUi("SIM-01", "GIMU-SIM 01 (L)", "SIM-01", isSimulated = true, supportsButton = true, side = BodySide.LEFT),
                SetupDeviceUi("SIM-02", "GIMU-SIM 02 (P)", "SIM-02", isSimulated = true, supportsButton = true, side = BodySide.RIGHT),
            ),
            assignment = SideAssignment("SIM-01", "SIM-02", SideAssignment.Method.SIMULATED_BUTTON),
            canSimulateButton = true,
        ),
        onAction = {},
        onBack = {},
        onOpenDevices = {},
    )
}
