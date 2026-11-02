package com.example.zpi_android.ui.mainscreen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.data.simulation.SimulatedHistoryGenerator
import com.example.zpi_android.ui.common.components.AppIcons
import com.example.zpi_android.ui.common.components.ErrorBanner
import com.example.zpi_android.ui.exercise.TemplateListItem
import com.example.zpi_android.ui.exercise.describe
import com.example.zpi_android.ui.exercise.formatDateTime
import com.example.zpi_android.ui.exercise.formatLastRun
import com.example.zpi_android.ui.exercise.formatPercent
import com.example.zpi_android.ui.exercise.formatVolume
import com.example.zpi_android.ui.exercise.setsCountLabel
import com.example.zpi_android.ui.exercise.summary.TestBadge
import com.example.zpi_android.ui.history.rowSummary
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Red400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950
import java.time.ZoneId
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

private val Emerald400 = Color(0xFF34D399)

/**
 * Konto zalogowanego użytkownika do menu konta na ekranie Start.
 *
 * @property email adres konta; `null`, gdy niedostępny
 * @property isSigningOut trwa wylogowywanie – przycisk jest wtedy nieaktywny
 */
data class AccountInfo(val email: String?, val isSigningOut: Boolean)

/** Akcje ekranu Start – nawigacja należy do AppNavigation. */
data class MainScreenActions(
    /** Wylogowanie (z menu konta w nagłówku). */
    val onLogout: () -> Unit,
    /** Przejście do listy szablonów. */
    val onOpenTemplates: () -> Unit,
    /** Przejście do ekranu urządzeń. */
    val onOpenDevices: () -> Unit,
    /** Przejście do Historii. */
    val onOpenHistory: () -> Unit,
    /** Przejście do Statystyk. */
    val onOpenStatistics: () -> Unit,
    /** Otwarcie podsumowania ćwiczenia. */
    val onOpenExercise: (exerciseId: String) -> Unit,
    /** Drugi argument: czy szablon wymaga przygotowania (symetria → dwa moduły, montaż, strony). */
    val onStartExercise: (templateId: String, requiresSetup: Boolean) -> Unit,
)

/** Ekran Start: tydzień w liczbach, ostatni trening, szybki start i stan modułów. */
@Composable
fun MainScreenRoute(
    userName: String,
    account: AccountInfo,
    actions: MainScreenActions,
    viewModel: MainScreenViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(userName) { viewModel.onUserNameChanged(userName) }
    MainScreen(state, account, actions, onDismissError = viewModel::dismissError)
}

/** Widok ekranu Start dla gotowego [MainScreenUiState]. */
@Composable
fun MainScreen(state: MainScreenUiState, account: AccountInfo, actions: MainScreenActions, onDismissError: () -> Unit) {
    Scaffold(containerColor = Slate950) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.weight(1f)) {
                    ScreenHeader(
                        title = "Dzień dobry, ${state.name.ifBlank { "Użytkowniku" }.substringBefore(' ').substringBefore('_')}",
                        subtitle = "Twój tydzień, ostatni trening i szybki start.",
                    )
                }
                AccountMenuButton(account, onLogout = actions.onLogout)
            }
            state.errorMessage?.let { ErrorBanner(it, onDismissError) }

            if (state.isLoading) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Cyan400) }
            } else {
                WeekCards(state, actions)
                QuickStartCard(state, actions)
                LastTrainingCard(state.lastTraining, actions)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Ikona konta w nagłówku Startu: menu z adresem e-mail i wylogowaniem. */
@Composable
private fun AccountMenuButton(account: AccountInfo, onLogout: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(AppIcons.AccountCircle, contentDescription = "Konto", tint = Slate400, modifier = Modifier.size(30.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = Slate900) {
            Text(
                account.email ?: "Konto użytkownika",
                color = Slate400,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            HorizontalDivider(color = Slate800)
            DropdownMenuItem(
                text = { Text(if (account.isSigningOut) "Wylogowywanie…" else "Wyloguj się", color = Red400, fontWeight = FontWeight.SemiBold) },
                leadingIcon = { Icon(AppIcons.Logout, contentDescription = null, tint = Red400) },
                enabled = !account.isSigningOut,
                onClick = {
                    expanded = false
                    onLogout()
                },
            )
        }
    }
}

@Composable
private fun WeekCards(state: MainScreenUiState, actions: MainScreenActions) {
    val week = state.week
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard("Treningi w tym tygodniu", week.trainings.toString(), if (week.sets > 0) setsCountLabel(week.sets) else "od poniedziałku", Modifier.weight(1f), onClick = actions.onOpenStatistics)
        MetricCard("Podniesiony ciężar", week.volumeKg?.let(::formatVolume) ?: "—", "w tym tygodniu", Modifier.weight(1f), onClick = actions.onOpenStatistics)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetricCard(
            label = "Połączone moduły",
            value = state.connectedDevices.toString(),
            note = if (state.connectedDevices == 0) "dotknij, aby połączyć" else "gotowe do treningu",
            modifier = Modifier.weight(1f),
            valueColor = if (state.connectedDevices > 0) Emerald400 else Slate200,
            onClick = actions.onOpenDevices,
        )
        val symmetry = state.lastTraining?.rowSummary()?.symmetryPercent
        MetricCard(
            label = "Symetria",
            value = symmetry?.let(::formatPercent) ?: "—",
            note = if (symmetry != null) "ostatni trening" else "brak pomiaru w ostatnim treningu",
            modifier = Modifier.weight(1f),
            isTest = state.lastTraining?.rowSummary()?.symmetryIsTest == true && symmetry != null,
        )
    }
    if (week.includesSimulated) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TestBadge("SYMULACJA")
            Text("W tym tygodniu są dane testowe – to nie są pomiary.", color = Slate400, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalTime::class)
@Composable
private fun QuickStartCard(state: MainScreenUiState, actions: MainScreenActions) {
    AppCard {
        SectionTitle("Rozpocznij trening", if (state.quickStart.isEmpty()) "Wybierz szablon ćwiczenia" else "Ostatnio używane szablony")
        val now = Clock.System.now()
        state.quickStart.forEach { item -> QuickStartRow(item, now) { actions.onStartExercise(item.template.id, item.requiresSetup) } }
        if (state.quickStart.isEmpty() && state.isSignedIn) {
            Text("Nie masz jeszcze własnych szablonów – dodaj pierwszy na liście szablonów.", color = Slate400, fontSize = 12.sp)
        }
        Button(onClick = actions.onOpenTemplates, modifier = Modifier.fillMaxWidth()) { Text("Wszystkie szablony", fontWeight = FontWeight.Bold) }
        OutlinedButton(onClick = actions.onOpenDevices, modifier = Modifier.fillMaxWidth()) { Text("Połącz urządzenia") }
    }
}

@OptIn(ExperimentalTime::class)
@Composable
private fun QuickStartRow(item: TemplateListItem, now: kotlin.time.Instant, onStart: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.template.name, color = Slate200, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val plan = "${setsCountLabel(item.plan.sets.size)} · ${item.plan.sets.first().describe()}"
            val lastRun = item.usage?.let { " · ${formatLastRun(it.lastRunAt, now)}" }.orEmpty()
            Text(plan + lastRun + if (item.requiresSetup) " · symetria" else "", color = Slate500, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        FilledIconButton(
            onClick = onStart,
            modifier = Modifier.size(44.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Cyan400, contentColor = Slate950),
        ) {
            Icon(AppIcons.PlayArrow, contentDescription = "Rozpocznij: ${item.template.name}")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LastTrainingCard(entry: HistoryEntry?, actions: MainScreenActions) {
    AppCard {
        SectionTitle("Ostatni trening", entry?.let { formatDateTime(it.startedAtEpochMs) } ?: "Najnowsza zapisana sesja")
        if (entry == null) {
            EmptyData("Brak zapisanych treningów", "Po pierwszej sesji jej podsumowanie pojawi się tutaj.")
            return@AppCard
        }
        val summary = entry.rowSummary()
        Column(
            Modifier.fillMaxWidth().clickable { actions.onOpenExercise(entry.exerciseId) },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(entry.name, color = Slate200, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("›", color = Slate400, fontSize = 18.sp)
            }
            if (summary.hasResult) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(setsCountLabel(summary.sets), color = Slate400, fontSize = 13.sp)
                    summary.reps?.let { Text("$it powt.", color = Cyan400, fontSize = 13.sp) }
                    summary.volumeKg?.let { Text("= ${formatVolume(it)}", color = Slate200, fontSize = 13.sp) }
                }
            } else {
                Text("Zapisany bez wyników analizy", color = Slate500, fontSize = 12.sp)
            }
            if (entry.isSimulated) TestBadge("SYMULACJA")
        }
        TextButton(onClick = actions.onOpenHistory, modifier = Modifier.align(Alignment.End)) { Text("Cała historia", color = Cyan400) }
    }
}

// ---------------------------------------------------------------------------------------------
// Elementy wizualne ekranu
// ---------------------------------------------------------------------------------------------

@Composable
private fun ScreenHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = Slate200, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
        Text(subtitle, color = Slate400, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun MetricCard(
    label: String,
    value: String,
    note: String,
    modifier: Modifier,
    valueColor: Color? = null,
    isTest: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Card(
        modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier,
        colors = CardDefaults.cardColors(containerColor = Slate900),
        border = BorderStroke(1.dp, Slate800),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, color = Slate400, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f, fill = false))
                if (isTest) TestBadge()
            }
            Text(value, color = valueColor ?: if (value == "—") Slate200 else Cyan400, fontSize = 27.sp, fontWeight = FontWeight.Black, maxLines = 1)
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

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = Slate200, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Slate500, fontSize = 12.sp)
    }
}

@Composable
private fun EmptyData(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Slate200, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = Slate400, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

// ---------------------------------------------------------------------------------------------
// Podgląd
// ---------------------------------------------------------------------------------------------

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 1100)
@Composable
private fun MainScreenPreview() {
    val now = System.currentTimeMillis()
    val entries = SimulatedHistoryGenerator.generate(now, ZoneId.systemDefault())
    MainScreen(
        state = MainScreenUiState(
            name = "Kierownik",
            isLoading = false,
            week = weekSummary(entries, now, ZoneId.systemDefault()),
            lastTraining = entries.maxByOrNull { it.startedAtEpochMs },
            connectedDevices = 2,
            isSignedIn = true,
        ),
        account = AccountInfo(email = "jan.kowalski@example.com", isSigningOut = false),
        actions = MainScreenActions({}, {}, {}, {}, {}, {}, { _, _ -> }),
        onDismissError = {},
    )
}
