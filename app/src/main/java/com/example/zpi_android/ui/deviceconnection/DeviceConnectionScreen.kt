package com.example.zpi_android.ui.deviceconnection

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.BuildConfig
import com.example.zpi_android.data.ble.BluetoothAvailability
import com.example.zpi_android.data.ble.BluetoothPermissions
import com.example.zpi_android.data.ble.CompositeSensorManager
import com.example.zpi_android.data.simulation.SimulatedDevice
import com.example.zpi_android.data.simulation.SimulatedSide
import com.example.zpi_android.data.simulation.SimulationProfile
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.InfoChip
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

/** Akcent trybu testowego – wyraźnie inny niż cyjan aplikacji, żeby symulacji nie pomylić z pomiarem. */
private val SimulationAccent = Color(0xFFFBBF24)
private val ConnectedGreen = Color(0xFF34D399)

// ---------------------------------------------------------------------------------------------
// Route: uprawnienia, włączanie Bluetooth i przejście do ustawień – wszystko, co wymaga Activity
// ---------------------------------------------------------------------------------------------

/** Ekran urządzeń GIMU z obsługą uprawnień i włączania Bluetooth. */
@Composable
fun DeviceConnectionRoute(
    /** Podane, gdy ekran otwarto z przygotowania ćwiczenia – wtedy pojawia się górny pasek ze strzałką powrotu. */
    onBack: (() -> Unit)? = null,
    /** Otwarcie instrukcji montażu modułów. */
    onOpenMountingGuide: () -> Unit = {},
    viewModel: DeviceConnectionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = BluetoothPermissions.REQUIRED.all { result[it] == true || context.isPermissionGranted(it) }
        // Po odmowie z „nie pytaj ponownie” system przestaje pokazywać okno – zostają ustawienia aplikacji.
        val activity = context.findActivity()
        val permanentlyDenied = !granted && activity != null &&
            BluetoothPermissions.REQUIRED.none { activity.shouldShowRequestPermissionRationale(it) }
        viewModel.onAction(DeviceConnectionAction.PermissionsResult(granted, permanentlyDenied))
    }
    val enableBluetoothLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.onAction(DeviceConnectionAction.BluetoothEnableReturned)
    }

    // Przy każdym powrocie na ekran (np. z ustawień systemu) sprawdzamy uprawnienia i stan Bluetooth od nowa.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAction(DeviceConnectionAction.PermissionsChecked(BluetoothPermissions.REQUIRED.all(context::isPermissionGranted)))
    }

    val requestPermissions = { permissionLauncher.launch(BluetoothPermissions.REQUIRED) }
    val openAppSettings = {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }
    val enableBluetooth = {
        // Systemowe okno „Włączyć Bluetooth?” wymaga BLUETOOTH_CONNECT – bez niego najpierw prosimy o uprawnienia.
        if (context.isPermissionGranted(Manifest.permission.BLUETOOTH_CONNECT)) {
            runCatching { enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
        } else {
            permissionLauncher.launch(BluetoothPermissions.REQUIRED)
        }
        Unit
    }

    DeviceConnectionScreen(
        state = state,
        onAction = viewModel::onAction,
        onScan = {
            when {
                state.permission == PermissionStatus.PERMANENTLY_DENIED -> openAppSettings()
                state.permission != PermissionStatus.GRANTED -> requestPermissions()
                state.bluetooth == BluetoothAvailability.OFF -> enableBluetooth()
                else -> viewModel.onAction(DeviceConnectionAction.StartScan)
            }
        },
        onRequestPermissions = requestPermissions,
        onOpenAppSettings = openAppSettings,
        onEnableBluetooth = enableBluetooth,
        onBack = onBack,
        onOpenMountingGuide = onOpenMountingGuide,
        // Narzędzia deweloperskie (nagrywanie surowych próbek) – tylko w buildzie z symulatorem.
        devTools = { if (BuildConfig.ENABLE_SIMULATED_GIMU) RawRecordingRoute() },
    )
}

private fun Context.isPermissionGranted(permission: String): Boolean =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

// ---------------------------------------------------------------------------------------------
// Ekran
// ---------------------------------------------------------------------------------------------

/** Widok ekranu urządzeń dla gotowego [DeviceConnectionUiState]. */
@Composable
fun DeviceConnectionScreen(
    state: DeviceConnectionUiState,
    onAction: (DeviceConnectionAction) -> Unit,
    onScan: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onBack: (() -> Unit)? = null,
    onOpenMountingGuide: () -> Unit = {},
    /** Dodatkowe panele deweloperskie na dole ekranu (np. nagrywanie surowych próbek). */
    devTools: @Composable () -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val message = state.message
    LaunchedEffect(message?.id) {
        if (message != null) {
            snackbarHostState.showSnackbar(message.text, withDismissAction = true)
            onAction(DeviceConnectionAction.DismissMessage)
        }
    }

    Scaffold(
        containerColor = Slate950,
        topBar = { if (onBack != null) BackTopBar(onBack) },
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = Slate800,
                    contentColor = if (message?.isError == true) Red400 else Slate200,
                    dismissActionContentColor = Slate300,
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader("Urządzenia GIMU", "Wyszukaj moduły pomiarowe w zasięgu Bluetooth i połącz do ${state.maxDevices} jednocześnie.")

            BluetoothStatusPanel(state, onRequestPermissions, onOpenAppSettings, onEnableBluetooth)

            ConnectedDevicesPanel(state, onAction)

            ScanButton(state, onScan, onStop = { onAction(DeviceConnectionAction.StopScan) })

            FoundDevicesPanel(state, onAction)

            OutlinedButton(onClick = onOpenMountingGuide, modifier = Modifier.fillMaxWidth()) {
                Text("Jak założyć moduł – instrukcja montażu", color = Slate200)
            }

            state.simulation?.let { SimulationPanel(it, state, onAction) }

            devTools()
        }
    }
}

/** Co blokuje prawdziwe BLE: brak uprawnień, wyłączony Bluetooth albo brak sprzętu. Gdy wszystko OK – nic. */
@Composable
private fun BluetoothStatusPanel(
    state: DeviceConnectionUiState,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
) {
    val simulationHint = if (state.simulation != null) " Możesz w tym czasie korzystać z symulowanych modułów (niżej)." else ""
    when {
        state.bluetooth == BluetoothAvailability.UNSUPPORTED -> AppPanel(borderColor = Red400.copy(alpha = 0.5f)) {
            PanelTitle("Bluetooth niedostępny", "To urządzenie nie obsługuje Bluetooth Low Energy, więc nie połączy się z modułami GIMU.$simulationHint")
        }
        state.permission != PermissionStatus.GRANTED -> AppPanel(borderColor = Cyan400.copy(alpha = 0.5f)) {
            if (state.permission == PermissionStatus.PERMANENTLY_DENIED) {
                PanelTitle(
                    "Brak dostępu do urządzeń w pobliżu",
                    "Uprawnienie zostało odrzucone. Włącz „Urządzenia w pobliżu” w ustawieniach aplikacji, aby wyszukiwać moduły.$simulationHint",
                )
                Button(onClick = onOpenAppSettings, modifier = Modifier.fillMaxWidth()) { Text("Otwórz ustawienia", fontWeight = FontWeight.Bold) }
            } else {
                PanelTitle(
                    "Potrzebny dostęp do urządzeń w pobliżu",
                    "Aplikacja używa go wyłącznie do wyszukania modułów GIMU i połączenia z nimi. Nie ustala Twojej lokalizacji." +
                        if (state.permission == PermissionStatus.DENIED) " Bez tego nie da się wyszukać modułów." else "",
                )
                Button(onClick = onRequestPermissions, modifier = Modifier.fillMaxWidth()) { Text("Zezwól", fontWeight = FontWeight.Bold) }
            }
        }
        state.bluetooth != BluetoothAvailability.ON -> AppPanel(borderColor = Cyan400.copy(alpha = 0.5f)) {
            val changing = state.bluetooth == BluetoothAvailability.TURNING_ON || state.bluetooth == BluetoothAvailability.TURNING_OFF
            PanelTitle(
                if (state.bluetooth == BluetoothAvailability.TURNING_ON) "Włączanie Bluetooth…" else "Bluetooth jest wyłączony",
                "Włącz Bluetooth, aby wyszukać i połączyć moduły.$simulationHint",
            )
            Button(onClick = onEnableBluetooth, enabled = !changing, modifier = Modifier.fillMaxWidth()) { Text("Włącz Bluetooth", fontWeight = FontWeight.Bold) }
        }
        else -> Unit
    }
}

@Composable
private fun ConnectedDevicesPanel(state: DeviceConnectionUiState, onAction: (DeviceConnectionAction) -> Unit) {
    AppPanel {
        PanelTitle("Połączone moduły (${state.connectedCount}/${state.maxDevices})", "Aktywne moduły przekazują dane do treningu.")
        HorizontalDivider(color = Slate800)
        if (state.activeDevices.isEmpty()) {
            EmptyState("Brak połączonych modułów", "Wyszukaj moduł poniżej i naciśnij „Połącz”.")
        } else {
            state.activeDevices.forEach { device ->
                DeviceCard(device) {
                    when (device.status) {
                        DeviceStatus.CONNECTED -> TextButton(onClick = { onAction(DeviceConnectionAction.Disconnect(device.id)) }) {
                            Text("Rozłącz", color = Slate300)
                        }
                        DeviceStatus.CONNECTING -> TextButton(onClick = { onAction(DeviceConnectionAction.Disconnect(device.id)) }) {
                            Text("Anuluj", color = Slate300)
                        }
                        DeviceStatus.LOST -> Column(horizontalAlignment = Alignment.End) {
                            TextButton(onClick = { onAction(DeviceConnectionAction.Connect(device.id)) }, enabled = state.canConnectMore) {
                                Text("Połącz ponownie", color = Cyan400)
                            }
                            TextButton(onClick = { onAction(DeviceConnectionAction.DismissLost(device.id)) }) { Text("Usuń", color = Slate400) }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanButton(state: DeviceConnectionUiState, onScan: () -> Unit, onStop: () -> Unit) {
    if (state.bluetooth == BluetoothAvailability.UNSUPPORTED) return
    if (state.isScanning) {
        OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, Cyan400)) {
            CircularProgressIndicator(Modifier.size(16.dp), color = Cyan400, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Wyszukiwanie… Zatrzymaj", color = Cyan400, fontWeight = FontWeight.Bold)
        }
    } else {
        Button(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
            Text(if (state.hasScanned) "Skanuj ponownie" else "Skanuj urządzenia", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FoundDevicesPanel(state: DeviceConnectionUiState, onAction: (DeviceConnectionAction) -> Unit) {
    AppPanel {
        PanelTitle("Dostępne urządzenia", "Moduły GIMU w zasięgu, jeszcze niepołączone.")
        HorizontalDivider(color = Slate800)
        when {
            state.foundDevices.isNotEmpty() -> {
                if (!state.canConnectMore) {
                    Text("Połączono już ${state.maxDevices} moduły – rozłącz jeden, aby połączyć inny.", color = Slate400, fontSize = 12.sp)
                }
                state.foundDevices.forEach { device ->
                    DeviceCard(device) {
                        TextButton(onClick = { onAction(DeviceConnectionAction.Connect(device.id)) }, enabled = state.canConnectMore) {
                            Text(if (device.status == DeviceStatus.FAILED) "Spróbuj ponownie" else "Połącz")
                        }
                    }
                }
            }
            state.isScanning -> EmptyState("Szukam modułów…", "Upewnij się, że moduł jest włączony i znajduje się blisko telefonu.")
            state.hasScanned -> EmptyState("Nie wykryto modułów", "Sprawdź, czy moduł jest włączony i w zasięgu, a potem skanuj ponownie.")
            else -> EmptyState("Rozpocznij wyszukiwanie", "Naciśnij „Skanuj urządzenia”, aby znaleźć moduły w pobliżu.")
        }
    }
}

/** Karta modułu: nazwa, identyfikator, status, diagnostyka i akcje. */
@Composable
private fun DeviceCard(device: GimuDeviceUi, actions: @Composable () -> Unit) {
    val border = when (device.status) {
        DeviceStatus.LOST, DeviceStatus.FAILED -> Red400.copy(alpha = 0.6f)
        else -> if (device.isSimulated) SimulationAccent.copy(alpha = 0.45f) else Slate800
    }
    Card(colors = CardDefaults.cardColors(containerColor = Slate950), border = BorderStroke(1.dp, border), shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(device.name, color = Slate200, fontWeight = FontWeight.SemiBold)
                    if (device.isSimulated) SimulationBadge()
                }
                Text(
                    buildString {
                        append(device.shortId)
                        device.side?.let { append(" · strona ${if (it == SimulatedSide.LEFT) "lewa" else "prawa"}") }
                    },
                    color = Slate500,
                    fontSize = 11.sp,
                )
                StatusLine(device)
            }
            actions()
        }
    }
}

@Composable
private fun StatusLine(device: GimuDeviceUi) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (device.status == DeviceStatus.CONNECTING || device.status == DeviceStatus.DISCONNECTING) {
            CircularProgressIndicator(Modifier.size(12.dp), color = Cyan400, strokeWidth = 1.5.dp)
        }
        val (text, color) = statusText(device)
        Text(text, color = color, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

/** Opis stanu po polsku, razem z diagnostyką strumienia dla połączonych modułów. */
internal fun statusText(device: GimuDeviceUi): Pair<String, Color> = when (device.status) {
    DeviceStatus.AVAILABLE -> "Dostępny" to Slate400
    DeviceStatus.CONNECTING -> "Łączenie…" to Cyan400
    DeviceStatus.DISCONNECTING -> "Rozłączanie…" to Slate400
    DeviceStatus.LOST -> "Utracono połączenie" to Red400
    DeviceStatus.FAILED -> "${device.failureReason ?: "Nie udało się połączyć"}" to Red400
    DeviceStatus.CONNECTED -> {
        val stream = device.stream
        when {
            stream == null -> "Połączony · czekam na dane…" to Cyan400
            stream.lastSampleAgeMs > NO_DATA_WARNING_MS ->
                "Połączony · brak danych od ${stream.lastSampleAgeMs / 1_000} s" to Red400
            stream.reportedHz != CompositeSensorManager.TARGET_REFRESH_HZ ->
                "Aktywny · ${stream.samplesPerSecond} próbek/s (moduł: ${stream.reportedHz} Hz, ustawiam ${CompositeSensorManager.TARGET_REFRESH_HZ} Hz…)" to Cyan400
            else -> buildString {
                append("Aktywny · ${stream.samplesPerSecond} próbek/s")
                if (stream.lossPercent > 0) append(" · utracone ${stream.lossPercent} %")
            } to if (stream.lossPercent >= LOSS_WARNING_PERCENT) Red400 else ConnectedGreen
        }
    }
}

private const val NO_DATA_WARNING_MS = 2_000L
private const val LOSS_WARNING_PERCENT = 5

@Composable
private fun SimulationBadge() {
    Surface(color = SimulationAccent.copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp)) {
        // Jedna linia – przy długiej nazwie modułu odznaka nie może się łamać („SYMULAC / JA”).
        Text(
            "SYMULACJA",
            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            color = SimulationAccent,
            fontSize = 9.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            softWrap = false,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Panel symulacji – widoczny tylko, gdy BuildConfig.ENABLE_SIMULATED_GIMU
// ---------------------------------------------------------------------------------------------

@Composable
private fun SimulationPanel(simulation: SimulationPanelUi, state: DeviceConnectionUiState, onAction: (DeviceConnectionAction) -> Unit) {
    AppPanel(borderColor = SimulationAccent.copy(alpha = 0.6f)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SimulationBadge()
            Text("Tryb testowy", color = SimulationAccent, fontWeight = FontWeight.Bold)
        }
        PanelTitle(
            "Symulowane moduły GIMU",
            "Dane są generowane w aplikacji i nie pochodzą z czujników. Panel jest dostępny tylko w wersji developerskiej.",
        )
        Button(
            onClick = { onAction(DeviceConnectionAction.AddSimulatedDevice) },
            enabled = simulation.canAddDevice,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = SimulationAccent, contentColor = Slate950),
        ) {
            Text("Dodaj symulowane urządzenie", fontWeight = FontWeight.Bold)
        }
        Text("Dodane moduły pojawiają się w „Dostępnych urządzeniach” – łączysz je tak jak prawdziwe.", color = Slate500, fontSize = 12.sp, lineHeight = 16.sp)

        HorizontalDivider(color = Slate800)
        PanelTitle("Przebieg ruchu", "Wspólny dla wszystkich symulowanych modułów; zmiana zaczyna przebieg od nowa.")
        Column {
            simulation.presets.forEach { preset ->
                ProfileRow(preset, selected = preset.name == simulation.profile.name) {
                    onAction(DeviceConnectionAction.SelectSimulationProfile(preset.name))
                }
            }
        }

        if (simulation.devices.isNotEmpty()) {
            HorizontalDivider(color = Slate800)
            PanelTitle("Sterowanie modułami", "Testy zatrzymania strumienia i niespodziewanej utraty połączenia.")
            simulation.devices.forEach { device ->
                val connected = state.activeDevices.any { it.id == device.id && it.status == DeviceStatus.CONNECTED }
                SimulatedDeviceControls(device, connected, onAction)
            }
        }
    }
}

@Composable
private fun ProfileRow(profile: SimulationProfile, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = SimulationAccent, unselectedColor = Slate500))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(profile.name, color = Slate200, fontSize = 14.sp)
            Text(profile.describe(), color = Slate500, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}

/** Krótki opis parametrów profilu, np. „powt. 2,0 s · pauza 6 s co 8 powt. · symetria 85 % (silniejsza P)”. */
internal fun SimulationProfile.describe(): String = buildString {
    append("powt. %.1f s".format(repDurationMs / 1_000.0).replace('.', ','))
    append(" · pauza ${pauseBetweenSetsMs / 1_000} s co $repsPerSet powt.")
    append(" · ${"%.1f".format(amplitudeMs2).replace('.', ',')} m/s²")
    if (symmetryPercent < 100) append(" · symetria $symmetryPercent % (silniejsza ${dominantSide.shortLabel})")
    if (rightSideLagMs > 0) append(" · P opóźniona $rightSideLagMs ms")
    if (packetLossPercent > 0) append(" · straty $packetLossPercent %")
}

@Composable
private fun SimulatedDeviceControls(device: SimulatedDevice, connected: Boolean, onAction: (DeviceConnectionAction) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(device.name, color = Slate200, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (device.isStreamingPaused) InfoChip("strumień wstrzymany")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { onAction(DeviceConnectionAction.SetSimulatedStreamingPaused(device.id, !device.isStreamingPaused)) }, enabled = connected) {
                Text(if (device.isStreamingPaused) "Wznów dane" else "Wstrzymaj dane", color = if (connected) SimulationAccent else Slate500, fontSize = 13.sp)
            }
            TextButton(onClick = { onAction(DeviceConnectionAction.SimulateConnectionLoss(device.id)) }, enabled = connected) {
                Text("Zerwij połączenie", color = if (connected) SimulationAccent else Slate500, fontSize = 13.sp)
            }
            TextButton(onClick = { onAction(DeviceConnectionAction.RemoveSimulatedDevice(device.id)) }) {
                Text("Usuń", color = Slate400, fontSize = 13.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Podgląd
// ---------------------------------------------------------------------------------------------

@Preview(showBackground = true, backgroundColor = 0xFF020617)
@Composable
private fun DeviceConnectionScreenPreview() {
    val connected = GimuDeviceUi(
        id = "D4:8A:FC:12:3F:A1", name = "czujnik", shortId = "…3F:A1", status = DeviceStatus.CONNECTED, isSimulated = false,
        stream = StreamStats(samplesPerSecond = 99, reportedHz = 100, lossPercent = 1, lastSampleAgeMs = 20),
    )
    val lost = GimuDeviceUi(id = "SIM-02", name = "GIMU-SIM 02 (P)", shortId = "SIM-02", status = DeviceStatus.LOST, isSimulated = true, side = SimulatedSide.RIGHT)
    val found = GimuDeviceUi(id = "SIM-01", name = "GIMU-SIM 01 (L)", shortId = "SIM-01", status = DeviceStatus.AVAILABLE, isSimulated = true, side = SimulatedSide.LEFT)
    DeviceConnectionScreen(
        state = DeviceConnectionUiState(
            bluetooth = BluetoothAvailability.ON,
            permission = PermissionStatus.GRANTED,
            hasScanned = true,
            activeDevices = listOf(connected, lost),
            foundDevices = listOf(found),
            simulation = SimulationPanelUi(
                devices = listOf(SimulatedDevice("SIM-01", "GIMU-SIM 01 (L)", SimulatedSide.LEFT), SimulatedDevice("SIM-02", "GIMU-SIM 02 (P)", SimulatedSide.RIGHT)),
                profile = SimulationProfile.SYMMETRIC,
                presets = SimulationProfile.PRESETS,
                canAddDevice = true,
            ),
        ),
        onAction = {},
        onScan = {},
        onRequestPermissions = {},
        onOpenAppSettings = {},
        onEnableBluetooth = {},
    )
}
