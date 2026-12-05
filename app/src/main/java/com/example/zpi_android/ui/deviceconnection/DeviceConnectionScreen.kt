package com.example.zpi_android.ui.deviceconnection

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Red400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate300
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate950

private val ConnectedGreen = Color(0xFF34D399)

private val BLUETOOTH_PERMISSIONS = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

@Composable
fun DeviceConnectionRoute(
    onOpenMountingGuide: () -> Unit,
    onBack: (() -> Unit)? = null,
    viewModel: DeviceConnectionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = BLUETOOTH_PERMISSIONS.all { result[it] == true || context.isPermissionGranted(it) }
        // Po odmowie z „nie pytaj ponownie” system nie pokazuje już okna – zostają ustawienia aplikacji.
        val activity = context.findActivity()
        val permanentlyDenied = !granted && activity != null &&
            BLUETOOTH_PERMISSIONS.none { activity.shouldShowRequestPermissionRationale(it) }
        viewModel.onAction(DeviceConnectionAction.PermissionsResult(granted, permanentlyDenied))
    }
    val enableBluetoothLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.onAction(DeviceConnectionAction.BluetoothChecked(context.bluetoothAvailability()))
    }

    // Powrót z ustawień systemu: uprawnienia i Bluetooth mogły się zmienić.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAction(DeviceConnectionAction.PermissionsChecked(BLUETOOTH_PERMISSIONS.all(context::isPermissionGranted)))
        viewModel.onAction(DeviceConnectionAction.BluetoothChecked(context.bluetoothAvailability()))
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                viewModel.onAction(DeviceConnectionAction.BluetoothChecked(receiverContext.bluetoothAvailability()))
            }
        }
        context.registerReceiver(receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }

    val requestPermissions = { permissionLauncher.launch(BLUETOOTH_PERMISSIONS) }
    val openAppSettings = {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }
    val enableBluetooth = {
        // Systemowe okno „Włączyć Bluetooth?” wymaga BLUETOOTH_CONNECT.
        if (context.isPermissionGranted(Manifest.permission.BLUETOOTH_CONNECT)) {
            runCatching { enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
        } else {
            permissionLauncher.launch(BLUETOOTH_PERMISSIONS)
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
        onOpenMountingGuide = onOpenMountingGuide,
        onBack = onBack,
    )
}

private fun Context.isPermissionGranted(permission: String): Boolean =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private fun Context.bluetoothAvailability(): BluetoothAvailability {
    val adapter = getSystemService(BluetoothManager::class.java)?.adapter
    return when {
        adapter == null || !packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) -> BluetoothAvailability.UNSUPPORTED
        adapter.isEnabled -> BluetoothAvailability.ON
        else -> BluetoothAvailability.OFF
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@Composable
fun DeviceConnectionScreen(
    state: DeviceConnectionUiState,
    onAction: (DeviceConnectionAction) -> Unit,
    onScan: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onOpenMountingGuide: () -> Unit,
    onBack: (() -> Unit)? = null,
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
        }
    }
}

@Composable
private fun BluetoothStatusPanel(
    state: DeviceConnectionUiState,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
) {
    when {
        state.bluetooth == BluetoothAvailability.UNSUPPORTED -> AppPanel(borderColor = Red400.copy(alpha = 0.5f)) {
            PanelTitle("Bluetooth niedostępny", "To urządzenie nie obsługuje Bluetooth Low Energy, więc nie połączy się z modułami GIMU.")
        }
        state.permission != PermissionStatus.GRANTED -> AppPanel(borderColor = Cyan400.copy(alpha = 0.5f)) {
            if (state.permission == PermissionStatus.PERMANENTLY_DENIED) {
                PanelTitle(
                    "Brak dostępu do urządzeń w pobliżu",
                    "Uprawnienie zostało odrzucone. Włącz „Urządzenia w pobliżu” w ustawieniach aplikacji, aby wyszukiwać moduły.",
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
        state.bluetooth == BluetoothAvailability.OFF -> AppPanel(borderColor = Cyan400.copy(alpha = 0.5f)) {
            PanelTitle("Bluetooth jest wyłączony", "Włącz Bluetooth, aby wyszukać i połączyć moduły.")
            Button(onClick = onEnableBluetooth, modifier = Modifier.fillMaxWidth()) { Text("Włącz Bluetooth", fontWeight = FontWeight.Bold) }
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

@Composable
private fun DeviceCard(device: GimuDeviceUi, actions: @Composable () -> Unit) {
    val border = when (device.status) {
        DeviceStatus.LOST, DeviceStatus.FAILED -> Red400.copy(alpha = 0.6f)
        else -> Slate800
    }
    Card(colors = CardDefaults.cardColors(containerColor = Slate950), border = BorderStroke(1.dp, border), shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(device.name, color = Slate200, fontWeight = FontWeight.SemiBold)
                Text(device.shortId, color = Slate500, fontSize = 11.sp)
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

internal fun statusText(device: GimuDeviceUi): Pair<String, Color> = when (device.status) {
    DeviceStatus.AVAILABLE -> "Dostępny" to Slate400
    DeviceStatus.CONNECTING -> "Łączenie…" to Cyan400
    DeviceStatus.DISCONNECTING -> "Rozłączanie…" to Slate400
    DeviceStatus.LOST -> "Utracono połączenie" to Red400
    DeviceStatus.FAILED -> (device.failureReason ?: "Nie udało się połączyć") to Red400
    DeviceStatus.CONNECTED -> {
        val stream = device.stream
        when {
            stream == null -> "Połączony · czekam na dane…" to Cyan400
            stream.lastSampleAgeMs > NO_DATA_WARNING_MS ->
                "Połączony · brak danych od ${stream.lastSampleAgeMs / 1_000} s" to Red400
            else -> "Aktywny · ${stream.framesPerSecond} ramek/s · ${stream.samplesPerSecond} próbek/s" +
                device.connectionIntervalMs?.let { " · odstęp łącza ${formatInterval(it)} ms" }.orEmpty() to ConnectedGreen
        }
    }
}

private const val NO_DATA_WARNING_MS = 2_000L

/** 15.0 as "15", 7.5 as "7,5". */
private fun formatInterval(intervalMs: Double): String =
    if (intervalMs % 1.0 == 0.0) intervalMs.toInt().toString() else intervalMs.toString().replace('.', ',')

@Preview(showBackground = true, backgroundColor = 0xFF020617)
@Composable
private fun DeviceConnectionScreenPreview() {
    val connected = GimuDeviceUi(
        id = "D4:8A:FC:12:3F:A1", name = "czujnik", shortId = "…3F:A1", status = DeviceStatus.CONNECTED,
        stream = StreamStats(framesPerSecond = 66, samplesPerSecond = 100, lastSampleAgeMs = 20),
        connectionIntervalMs = 15.0,
    )
    val lost = GimuDeviceUi(id = "D4:8A:FC:12:40:07", name = "czujnik", shortId = "…40:07", status = DeviceStatus.LOST)
    val found = GimuDeviceUi(id = "D4:8A:FC:12:41:B2", name = "czujnik", shortId = "…41:B2", status = DeviceStatus.AVAILABLE)
    DeviceConnectionScreen(
        state = DeviceConnectionUiState(
            bluetooth = BluetoothAvailability.ON,
            permission = PermissionStatus.GRANTED,
            hasScanned = true,
            activeDevices = listOf(connected, lost),
            foundDevices = listOf(found),
        ),
        onAction = {},
        onScan = {},
        onRequestPermissions = {},
        onOpenAppSettings = {},
        onEnableBluetooth = {},
        onOpenMountingGuide = {},
    )
}
