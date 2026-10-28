package com.example.zpi_android.ui.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.data.simulation.SimulatedHistoryGenerator
import com.example.zpi_android.ui.common.charts.ChartColors
import com.example.zpi_android.ui.common.charts.ChartSeries
import com.example.zpi_android.ui.common.charts.GimuBarChart
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.ChoiceChips
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.ErrorBanner
import com.example.zpi_android.ui.common.components.MenuTopBar
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.exercise.formatPercent
import com.example.zpi_android.ui.exercise.formatVolume
import com.example.zpi_android.ui.exercise.formatWeight
import com.example.zpi_android.ui.exercise.summary.StatGrid
import com.example.zpi_android.ui.exercise.summary.StatTile
import com.example.zpi_android.ui.exercise.summary.TestBadge
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Statystyki: przegląd zakresu i postęp wybranego szablonu. */
@Composable
fun StatisticsRoute(onOpenMenu: () -> Unit, viewModel: StatisticsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    StatisticsScreen(state, onOpenMenu, viewModel::selectRange, viewModel::selectTemplate, viewModel::dismissError)
}

/** Widok Statystyk dla gotowego [StatisticsUiState]. */
@Composable
fun StatisticsScreen(
    state: StatisticsUiState,
    onOpenMenu: () -> Unit,
    onSelectRange: (StatsRange) -> Unit,
    onSelectTemplate: (String) -> Unit,
    onDismissError: () -> Unit,
) {
    Scaffold(containerColor = Slate950, topBar = { MenuTopBar(onOpenMenu) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader("Statystyki", "Postęp liczony z zapisanych treningów, z uwzględnieniem Twoich korekt.")
            state.errorMessage?.let { ErrorBanner(it, onDismissError) }
            ChoiceChips(StatsRange.entries, state.range, label = { it.label }, onSelect = onSelectRange)

            val overview = state.overview
            when {
                state.isLoading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Cyan400)
                }
                !state.hasAnyTraining -> AppPanel {
                    EmptyState("Brak danych do statystyk", "Statystyki pojawią się po pierwszym treningu z zapisanymi seriami.")
                }
                overview == null -> AppPanel {
                    EmptyState("Brak treningów w tym zakresie", "Wybierz dłuższy zakres, np. „Całość”.")
                }
                else -> {
                    if (overview.includesSimulated) SimulatedNote()
                    OverviewSection(overview)
                    ProgressSection(state, onSelectTemplate)
                }
            }
        }
    }
}

@Composable
private fun SimulatedNote() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TestBadge("SYMULACJA")
        Text("W zakresie są dane testowe – to nie są pomiary.", color = Slate400, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun OverviewSection(overview: StatsOverview) {
    StatGrid(
        buildList<@Composable (Modifier) -> Unit> {
            add { m -> StatTile("Treningi", overview.trainings.toString(), m, highlight = true) }
            add { m -> StatTile("Serie", overview.sets.toString(), m) }
            overview.reps?.let { reps -> add { m -> StatTile("Powtórzenia", reps.toString(), m) } }
            overview.volumeKg?.let { volume -> add { m -> StatTile("Podniesiony ciężar", formatVolume(volume), m, note = "powtórzenia × ciężar") } }
        },
    )
    val labels = overview.weeks.map { it.weekStart.format(SHORT_DATE) }
    AppPanel {
        PanelTitle("Treningi w tygodniach", "Podpis = poniedziałek danego tygodnia")
        GimuBarChart(series = listOf(ChartSeries("Treningi", overview.weeks.map { it.trainings.toDouble() }, ChartColors.Primary)), yUnit = "", xLabels = labels)
    }
    if (overview.volumeKg != null) {
        AppPanel {
            PanelTitle("Podniesiony ciężar w tygodniach", "Suma ze wszystkich treningów tygodnia")
            GimuBarChart(series = listOf(ChartSeries("Ciężar", overview.weeks.map { it.volumeKg }, ChartColors.Secondary)), yUnit = "kg", xLabels = labels)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProgressSection(state: StatisticsUiState, onSelectTemplate: (String) -> Unit) {
    AppPanel(contentSpacing = 12.dp) {
        PanelTitle("Postęp ćwiczenia", "Wybierz szablon – kolejne słupki to kolejne treningi")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            state.templates.forEach { option ->
                FilterChip(
                    selected = option.templateId == state.selectedTemplateId,
                    onClick = { onSelectTemplate(option.templateId) },
                    label = { Text("${option.name} · ${option.trainings}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Slate900,
                        labelColor = Slate400,
                        selectedContainerColor = Cyan400.copy(alpha = 0.15f),
                        selectedLabelColor = Cyan400,
                    ),
                )
            }
        }
    }
    val progress = state.progress ?: return
    StatGrid(
        buildList<@Composable (Modifier) -> Unit> {
            add { m -> StatTile("Treningi", progress.points.size.toString(), m) }
            progress.bestWeightKg?.let { best -> add { m -> StatTile("Największy ciężar", "${formatWeight(best)} kg", m, highlight = true) } }
            progress.bestVolumeKg?.let { best -> add { m -> StatTile("Najlepszy trening", formatVolume(best), m, note = "podniesiony ciężar") } }
            progress.volumeChangePercent?.let { change ->
                add { m -> StatTile("Zmiana", signedPercent(change), m, note = "podniesiony ciężar: pierwszy → ostatni trening") }
            }
        },
    )
    ProgressChart("Podniesiony ciężar na trening", "kg", progress.points.map { it.startedAtEpochMs to it.volumeKg }, ChartColors.Secondary)
    ProgressChart("Największy ciężar", "kg", progress.points.map { it.startedAtEpochMs to it.maxWeightKg }, ChartColors.Primary)
    if (progress.settings.repCounting) {
        ProgressChart("Powtórzenia na trening", "", progress.points.map { it.startedAtEpochMs to it.reps?.toDouble() }, ChartColors.Primary)
    }
    val symmetry = progress.points.map { it.startedAtEpochMs to it.symmetryPercent }
    if (symmetry.any { it.second != null }) {
        ProgressChart(
            title = "Średnia symetria",
            unit = "%",
            values = symmetry,
            color = ChartColors.Right,
            maxY = 100.0,
            isTest = progress.symmetryIsTest,
            subtitle = "100 % = identycznie po obu stronach",
        )
    }
}

/** Słupki kolejnych treningów z datą pod spodem. Treningi bez danej wartości są pomijane (nie rysujemy zera). */
@Composable
private fun ProgressChart(
    title: String,
    unit: String,
    values: List<Pair<Long, Double?>>,
    color: androidx.compose.ui.graphics.Color,
    maxY: Double? = null,
    isTest: Boolean = false,
    subtitle: String? = null,
) {
    val known = values.mapNotNull { (time, value) -> value?.let { time to it } }
    if (known.isEmpty()) return
    AppPanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = Slate200, fontWeight = FontWeight.Bold)
            if (isTest) TestBadge("WYNIK TESTOWY")
        }
        if (subtitle != null) Text(subtitle, color = Slate400, fontSize = 12.sp)
        val zone = ZoneId.systemDefault()
        GimuBarChart(
            series = listOf(ChartSeries(title, known.map { it.second }, color)),
            yUnit = unit,
            maxY = maxY,
            xLabels = known.map { (time, _) -> localDate(time, zone).format(SHORT_DATE) },
        )
    }
}

private fun signedPercent(value: Double): String = (if (value > 0) "+" else "") + formatPercent(value)

private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM")

// ---------------------------------------------------------------------------------------------
// Podgląd
// ---------------------------------------------------------------------------------------------

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 2200)
@Composable
private fun StatisticsScreenPreview() {
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    val entries = StatisticsCalculator.inRange(SimulatedHistoryGenerator.generate(now, zone), StatsRange.DAYS_90, now, zone)
    val templates = StatisticsCalculator.templateOptions(entries)
    val selected = templates.firstOrNull { it.templateId == "sim-template-bench" }?.templateId
    StatisticsScreen(
        state = StatisticsUiState(
            isLoading = false,
            range = StatsRange.DAYS_90,
            overview = StatisticsCalculator.overview(entries, StatsRange.DAYS_90, now, zone),
            templates = templates,
            selectedTemplateId = selected,
            progress = selected?.let { StatisticsCalculator.progress(entries, it) },
            hasAnyTraining = true,
        ),
        onOpenMenu = {},
        onSelectRange = {},
        onSelectTemplate = {},
        onDismissError = {},
    )
}
