package com.example.zpi_android.ui.mainscreen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.ui.theme.*

private val Emerald400 = Color(0xFF34D399)

@Composable
fun MainScreenRoute(currentDestination: MainScreenDestination, userName: String, onOpenMenu: () -> Unit, onOpenTemplates: () -> Unit, onOpenDevices: () -> Unit, viewModel: MainScreenViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(userName) { viewModel.onUserNameChanged(userName) }
    MainScreen(currentDestination, state, onOpenMenu, onOpenTemplates, onOpenDevices)
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun MainScreen(current: MainScreenDestination, state: MainScreenUiState, onOpenMenu: () -> Unit, onOpenTemplates: () -> Unit, onOpenDevices: () -> Unit) {
    Scaffold(
        containerColor = Slate950,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { MenuButton(onOpenMenu) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Slate950),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (current) {
                MainScreenDestination.DASHBOARD -> DashboardContent(state, onOpenTemplates, onOpenDevices)
                MainScreenDestination.SENSORS -> SensorsContent(onOpenDevices)
                MainScreenDestination.HISTORY -> HistoryContent()
                MainScreenDestination.ANALYSIS -> AnalysisContent()
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DashboardContent(state: MainScreenUiState, onOpenTemplates: () -> Unit, onOpenDevices: () -> Unit) {
    ScreenHeader(
        title = "Dzień dobry, ${state.name.ifBlank { "Użytkowniku" }.substringBefore(' ').substringBefore('_')}",
        subtitle = "Oto najważniejsze informacje o Twoim treningu.",
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard("Symetria ruchu", state.symmetryPercent?.let { "%.1f%%".format(it) } ?: "—", "Dane z ostatniej sesji", Modifier.weight(1f))
        MetricCard("Aktywne czujniki", sensorCount(state), "Urządzenia połączone", Modifier.weight(1f))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard("Odchylenie osi", state.axisDeviationDegrees?.let { "%.1f°".format(it) } ?: "—", "Brak pomiaru", Modifier.weight(1f))
        MetricCard("Dzisiejsze serie", setCount(state), "Postęp treningu", Modifier.weight(1f))
    }
    AppCard {
        SectionTitle("Balans ostatniej serii", "Porównanie pracy lewej i prawej strony")
        EmptyData("Brak zarejestrowanej serii", "Wykres pojawi się po przesłaniu danych pomiarowych.")
    }
    AppCard {
        SectionTitle("Rozpocznij trening", "Przygotuj czujniki i wybierz szablon ćwiczenia")
        Button(onClick = onOpenTemplates, modifier = Modifier.fillMaxWidth()) { Text("Wybierz ćwiczenie", fontWeight = FontWeight.Bold) }
        OutlinedButton(onClick = onOpenDevices, modifier = Modifier.fillMaxWidth()) { Text("Połącz urządzenia") }
    }
    AppCard {
        SectionTitle("Ostatni trening", "Najnowsza zsynchronizowana sesja")
        EmptyData("Brak zapisanych treningów", "Po pierwszej sesji jej podsumowanie pojawi się tutaj.")
    }
}

@Composable
private fun SensorsContent(onOpenDevices: () -> Unit) {
    ScreenHeader("Czujniki", "Połączenia i stan baterii urządzeń.")
    Button(onClick = onOpenDevices, modifier = Modifier.fillMaxWidth()) { Text("+ Dodaj czujnik", fontWeight = FontWeight.Bold) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard("Wszystkie urządzenia", "—", "Oczekiwanie na Bluetooth", Modifier.weight(1f))
        MetricCard("Aktywne połączenia", "—", "Gotowe do aktualizacji", Modifier.weight(1f))
    }
    AppCard {
        SectionTitle("Twoje urządzenia", "Stan połączenia i poziom baterii")
        HorizontalDivider(color = Slate800)
        EmptyData("Nie dodano jeszcze czujników", "Dodaj urządzenie, aby zobaczyć je na liście.")
    }
}

@Composable
private fun HistoryContent() {
    ScreenHeader("Historia treningów", "Każda sesja to kolejny krok w stronę lepszej techniki.")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard("Średnia symetria", "—", "Na podstawie zapisanych sesji", Modifier.weight(1f))
        MetricCard("Najlepszy wynik", "—", "Brak zapisanych danych", Modifier.weight(1f))
    }
    AppCard {
        SectionTitle("Wszystkie sesje", "Wyszukuj ćwiczenia i porównuj wyniki")
        OutlinedTextField(value = "", onValueChange = {}, enabled = false, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Szukaj ćwiczenia...") }, singleLine = true)
        EmptyData("Brak zapisanych treningów", "Sesje pobrane z backendu pojawią się na tej liście.")
    }
}

@Composable
private fun AnalysisContent() {
    ScreenHeader("Analiza symetrii", "Parametry kinematyczne wybranej serii.")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard("Asymmetry Index", "—", "Brak danych", Modifier.weight(1f))
        MetricCard("Opóźnienie fazowe", "—", "Brak danych", Modifier.weight(1f))
    }
    MetricCard("Dysbalans siły", "—", "Brak danych pomiarowych", Modifier.fillMaxWidth())
    AppCard {
        SectionTitle("Odchylenie osi sztangi", "Wizualizacja danych z czujników IMU")
        EmptyData("Nie wybrano sesji", "Wybierz trening z historii, aby zobaczyć raport biomechaniczny.")
    }
}

@Composable
private fun ScreenHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = Slate200, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
        Text(subtitle, color = Slate400, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun MetricCard(label: String, value: String, note: String, modifier: Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = Slate900), border = BorderStroke(1.dp, Slate800), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(label, color = Slate400, fontSize = 12.sp, lineHeight = 16.sp)
            Text(value, color = if (value == "—") Slate200 else Cyan400, fontSize = 27.sp, fontWeight = FontWeight.Black)
            Text(note, color = Slate500, fontSize = 10.sp, lineHeight = 14.sp)
        }
    }
}

@Composable
private fun AppCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Slate900), border = BorderStroke(1.dp, Slate800), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

@Composable private fun SectionTitle(title: String, subtitle: String) { Column(verticalArrangement = Arrangement.spacedBy(3.dp)) { Text(title, color = Slate200, fontWeight = FontWeight.Bold); Text(subtitle, color = Slate500, fontSize = 12.sp) } }
@Composable private fun EmptyData(title: String, subtitle: String) { Column(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(title, color = Slate200, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Slate400, fontSize = 12.sp, lineHeight = 18.sp) } }
@Composable private fun MenuButton(onClick: () -> Unit) { IconButton(onClick = onClick) { Text("☰", color = Cyan400, style = MaterialTheme.typography.headlineSmall) } }
private fun sensorCount(state: MainScreenUiState): String = if (state.connectedSensors != null && state.totalSensors != null) "${state.connectedSensors} / ${state.totalSensors}" else "—"
private fun setCount(state: MainScreenUiState): String = if (state.completedSets != null && state.plannedSets != null) "${state.completedSets} / ${state.plannedSets}" else "—"
