package com.example.zpi_android.ui.deviceconnection

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.ui.theme.*

@Composable
fun DeviceConnectionRoute(onOpenMenu: () -> Unit, viewModel: DeviceConnectionViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DeviceConnectionScreen(state, viewModel::startScan, viewModel::onPairingNameChange, { viewModel.connectToDevice(it, state.pairingName) }, viewModel::disconnectDevice, onOpenMenu)
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun DeviceConnectionScreen(state: DeviceConnectionUiState, onScan: () -> Unit, onNameChange: (String) -> Unit, onConnect: (AvailableDevice) -> Unit, onDisconnect: (AvailableDevice) -> Unit, onOpenMenu: () -> Unit) {
    Scaffold(
        containerColor = Slate950,
        topBar = { TopAppBar(title = {}, navigationIcon = { IconButton(onClick = onOpenMenu) { Text("☰", color = Cyan400, style = MaterialTheme.typography.headlineSmall) } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Slate950)) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Dodaj czujnik", color = Slate200, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                Text("Wyszukaj urządzenie znajdujące się w zasięgu Bluetooth i połącz je z aplikacją.", color = Slate400, fontSize = 14.sp, lineHeight = 20.sp)
            }
            Button(onClick = onScan, enabled = !state.isScanning, modifier = Modifier.fillMaxWidth()) {
                if (state.isScanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Skanuj urządzenia", fontWeight = FontWeight.Bold)
            }
            DevicePanel {
                Text("Dostępne urządzenia", color = Slate200, fontWeight = FontWeight.Bold)
                Text("Urządzenia znalezione w zasięgu Bluetooth", color = Slate500, fontSize = 12.sp)
                HorizontalDivider(color = Slate800)
                if (!state.hasScanned) {
                    EmptyDevices("Rozpocznij wyszukiwanie", "Naciśnij „Skanuj urządzenia”, aby znaleźć czujniki w pobliżu.")
                } else {
                    if (state.availableDevices.isEmpty()) {
                        EmptyDevices("Nie wykryto urządzeń", "Sprawdź, czy czujnik jest włączony i znajduje się w zasięgu.")
                    } else {
                        OutlinedTextField(state.pairingName, onNameChange, Modifier.fillMaxWidth(), label = { Text("Nazwa urządzenia (opcjonalnie)") }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan400))
                        state.availableDevices.forEach { device -> DeviceCard(device, { onConnect(device) }, "Połącz") }
                    }
                }
            }
            if (state.connectedDevices.isNotEmpty()) {
                DevicePanel {
                    Text("Połączone urządzenia", color = Slate200, fontWeight = FontWeight.Bold)
                    state.connectedDevices.forEach { device -> DeviceCard(device, { onDisconnect(device) }, "Rozłącz") }
                }
            }
        }
    }
}

@Composable private fun DevicePanel(content: @Composable ColumnScope.() -> Unit) { Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Slate900), border = BorderStroke(1.dp, Slate800), shape = RoundedCornerShape(16.dp)) { Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content) } }
@Composable private fun EmptyDevices(title: String, subtitle: String) { Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) { Text(title, color = Slate200, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Slate400, fontSize = 12.sp, lineHeight = 18.sp) } }
@Composable private fun DeviceCard(device: AvailableDevice, action: () -> Unit, actionLabel: String) { Card(colors = CardDefaults.cardColors(containerColor = Slate950), border = BorderStroke(1.dp, Slate800), shape = RoundedCornerShape(12.dp)) { Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Surface(color = Cyan400.copy(alpha = .12f), shape = RoundedCornerShape(10.dp)) { Text(device.type.name, Modifier.padding(10.dp), color = Cyan400, fontSize = 10.sp, fontWeight = FontWeight.Black) }; Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(device.name, color = Slate200, fontWeight = FontWeight.SemiBold); Text("${device.id} · bateria ${device.battery}% · sygnał ${device.signal}", color = Slate500, fontSize = 11.sp) }; TextButton(onClick = action) { Text(actionLabel) } } } }
