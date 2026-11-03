package com.example.zpi_android.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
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
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.AppSearchField
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.ErrorBanner
import com.example.zpi_android.ui.common.components.InfoChip
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.exercise.formatPercent
import com.example.zpi_android.ui.exercise.formatVolume
import com.example.zpi_android.ui.exercise.setsCountLabel
import com.example.zpi_android.ui.exercise.summary.StatGrid
import com.example.zpi_android.ui.exercise.summary.StatTile
import com.example.zpi_android.ui.exercise.summary.TestBadge
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.distinctUntilChanged

private val WarningAccent = Color(0xFFFBBF24)

/** Historia treningów z wyszukiwaniem, pogrupowana po dniach. */
@Composable
fun HistoryRoute(
    onOpenExercise: (exerciseId: String) -> Unit,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    HistoryScreen(
        state = state,
        onQueryChange = viewModel::onQueryChange,
        onOpenExercise = onOpenExercise,
        onGenerateTestData = viewModel::generateTestData,
        onClearTestData = viewModel::clearTestData,
        onLoadMore = viewModel::loadNextPage,
        onDismissError = viewModel::dismissError,
    )
}

/** Widok Historii dla gotowego [HistoryUiState]. */
@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onQueryChange: (String) -> Unit,
    onOpenExercise: (String) -> Unit,
    onGenerateTestData: () -> Unit,
    onClearTestData: () -> Unit,
    onLoadMore: () -> Unit,
    onDismissError: () -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(listState, state.hasMore, state.isLoadingMore, state.isLoading) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .distinctUntilChanged()
            .collect { lastVisibleIndex ->
                val lastItemIndex = listState.layoutInfo.totalItemsCount - 1
                if (
                    lastVisibleIndex != null &&
                    lastVisibleIndex >= lastItemIndex - LOAD_MORE_THRESHOLD &&
                    state.hasMore && !state.isLoadingMore && !state.isLoading
                ) {
                    onLoadMore()
                }
            }
    }

    Scaffold(containerColor = Slate950) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            state = listState,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "search") { AppSearchField(state.query, onQueryChange, placeholder = "Szukaj treningu...") }
            item(key = "header") {
                ScreenHeader("Historia treningów", "Dotknij treningu, aby zobaczyć podsumowanie i poprawić serie.")
            }
            state.errorMessage?.let { message ->
                item(key = "error") { ErrorBanner(message, onDismissError) }
            }

            if (!state.isLoading && state.totalCount > 0) {
                item(key = "stats") {
                    StatGrid(
                        listOf<@Composable (Modifier) -> Unit>(
                            { m -> StatTile("Treningi", state.totalCount.toString(), m, note = "wszystkie zapisane") },
                            { m -> StatTile("Ten tydzień", state.thisWeekCount.toString(), m, note = "od poniedziałku", highlight = true) },
                        ),
                    )
                }
            }

            when {
                state.isLoading -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Cyan400)
                    }
                }
                state.totalCount == 0 -> item(key = "empty") {
                    AppPanel {
                        EmptyState("Brak zapisanych treningów", "Po pierwszym treningu jego podsumowanie pojawi się tutaj.")
                    }
                }
                state.days.isEmpty() -> item(key = "no-results") {
                    AppPanel {
                        EmptyState("Brak wyników", "Żaden trening nie pasuje do „${state.query.trim()}”.")
                    }
                }
                else -> state.days.forEach { day ->
                    item(key = "day-${day.date}") {
                        Text(day.label.replaceFirstChar { it.uppercase() }, color = Slate400, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    items(day.entries, key = { it.exerciseId }) { entry ->
                        HistoryRow(entry, onClick = { onOpenExercise(entry.exerciseId) })
                    }
                }
            }

            if (state.isLoadingMore) {
                item(key = "loading-more") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Cyan400)
                    }
                }
            }

            if (state.generatorAvailable) {
                item(key = "test-data") {
                    TestDataPanel(state.hasGeneratedData, onGenerateTestData, onClearTestData)
                }
            }
        }
    }
}

/** Wiersz treningu: nazwa, godzina, liczby z wyniku i oznaczenia (symulacja, usunięty szablon, do sprawdzenia). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryRow(entry: HistoryEntry, onClick: () -> Unit) {
    val summary = entry.rowSummary()
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Slate900),
        border = BorderStroke(1.dp, Slate800),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(entry.name, color = Slate200, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text("${formatTime(entry.startedAtEpochMs)}  ›", color = Slate400, fontSize = 13.sp)
            }
            if (summary.hasResult) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(setsCountLabel(summary.sets), color = Slate400, fontSize = 13.sp)
                    summary.reps?.let { Text("$it powt.", color = Cyan400, fontSize = 13.sp) }
                    summary.volumeKg?.let { Text("= ${formatVolume(it)}", color = Slate200, fontSize = 13.sp) }
                    summary.symmetryPercent?.let {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("symetria ${formatPercent(it)}", color = Slate400, fontSize = 13.sp)
                            if (summary.symmetryIsTest) TestBadge()
                        }
                    }
                }
            } else {
                Text("Zapisany bez wyników analizy", color = Slate500, fontSize = 12.sp)
            }
            val flags = entry.isSimulated || entry.templateDeleted || summary.inProgress
            if (flags) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (entry.isSimulated) TestBadge("SYMULACJA")
                    if (summary.inProgress) InfoChip("nieukończony")
                    if (entry.templateDeleted) InfoChip("szablon usunięty")
                }
            }
            if (summary.needsRepsCheck) {
                Text("Sprawdź powtórzenia – wykrycie różni się od planu", color = WarningAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Tylko build deweloperski: przykładowe treningi do sprawdzenia Historii i Statystyk. */
@Composable
private fun TestDataPanel(hasData: Boolean, onGenerate: () -> Unit, onClear: () -> Unit) {
    AppPanel(borderColor = WarningAccent.copy(alpha = 0.5f), contentSpacing = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TestBadge("DEV")
            Text("Dane testowe", color = Slate200, fontWeight = FontWeight.Bold)
        }
        PanelTitle(
            title = if (hasData) "Przykładowe treningi są wczytane" else "Brak przykładowych treningów",
            subtitle = "Około 20 treningów z ostatnich ${SimulatedHistoryGenerator.WEEKS} tygodni, oznaczonych „SYMULACJA”. " +
                "Są tylko w pamięci telefonu: nie trafiają do bazy i znikają po zamknięciu aplikacji.",
        )
        if (hasData) {
            OutlinedButton(onClick = onClear, modifier = Modifier.fillMaxWidth()) { Text("Usuń dane testowe") }
        } else {
            OutlinedButton(onClick = onGenerate, modifier = Modifier.fillMaxWidth()) { Text("Wygeneruj przykładowe treningi") }
        }
    }
}

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun formatTime(epochMs: Long): String =
    java.time.Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(TIME_FORMAT)

// ---------------------------------------------------------------------------------------------
// Podgląd
// ---------------------------------------------------------------------------------------------

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 1400)
@Composable
private fun HistoryScreenPreview() {
    val now = System.currentTimeMillis()
    val entries = SimulatedHistoryGenerator.generate(now, ZoneId.systemDefault())
    HistoryScreen(
        state = HistoryUiState(
            isLoading = false,
            days = entries.groupByDay(now, ZoneId.systemDefault()).take(5),
            totalCount = entries.size,
            thisWeekCount = entries.countThisWeek(now, ZoneId.systemDefault()),
            generatorAvailable = true,
            hasGeneratedData = true,
        ),
        onQueryChange = {},
        onOpenExercise = {},
        onGenerateTestData = {},
        onClearTestData = {},
        onLoadMore = {},
        onDismissError = {},
    )
}

private const val LOAD_MORE_THRESHOLD = 5
