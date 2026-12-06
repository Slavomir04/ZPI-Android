package com.example.zpi_android.ui.exercise.summary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.ChartData
import com.example.zpi_android.domain.exercise.ChartKeys
import com.example.zpi_android.domain.exercise.ChartRange
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTotals
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.SetCharts
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SymmetryRecord
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.session.RepetitionSymmetry
import com.example.zpi_android.domain.exercise.session.TiltRating
import com.example.zpi_android.ui.common.charts.ChartColors
import com.example.zpi_android.ui.common.charts.ChartLegend
import com.example.zpi_android.ui.common.charts.ChartSeries
import com.example.zpi_android.ui.common.charts.GimuBarChart
import com.example.zpi_android.ui.common.charts.GimuLineChart
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.exercise.formatAcceleration
import com.example.zpi_android.ui.exercise.formatCentimeters
import com.example.zpi_android.ui.exercise.formatClock
import com.example.zpi_android.ui.exercise.formatPause
import com.example.zpi_android.ui.exercise.formatPercent
import com.example.zpi_android.ui.exercise.formatSeconds
import com.example.zpi_android.ui.exercise.formatVelocity
import com.example.zpi_android.ui.exercise.formatVolume
import com.example.zpi_android.ui.exercise.formatWeight
import com.example.zpi_android.ui.exercise.setsCountLabel
import com.example.zpi_android.ui.exercise.tilt
import com.example.zpi_android.ui.exercise.tiltRatingLabel
import com.example.zpi_android.ui.exercise.tiltText
import com.example.zpi_android.ui.exercise.tiltThresholdsText
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950
import kotlin.math.abs

private val TestAccent = Color(0xFFFBBF24)

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, note: String? = null, highlight: Boolean = false, isTest: Boolean = false) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = Slate950),
        border = BorderStroke(1.dp, if (highlight) Cyan400.copy(alpha = 0.6f) else Slate800),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, color = Slate400, fontSize = 12.sp)
                if (isTest) TestBadge()
            }
            Text(value, color = if (highlight) Cyan400 else Slate200, fontSize = 22.sp, fontWeight = FontWeight.Black)
            if (note != null) Text(note, color = Slate500, fontSize = 11.sp, lineHeight = 14.sp)
        }
    }
}

@Composable
fun StatGrid(tiles: List<@Composable (Modifier) -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { tile -> tile(Modifier.weight(1f).fillMaxHeight()) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// Etykieta danych, które nie są pomiarem: TEST, WYNIK TESTOWY, SYMULACJA.
@Composable
fun TestBadge(text: String = "TEST") {
    Surface(color = TestAccent.copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp)) {
        Text(text, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), color = TestAccent, fontSize = 9.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
fun SetSummaryContent(
    record: SetRecord,
    settings: TrackingSettingsStep,
    editable: Boolean,
    onCorrect: (reps: Int?, weightKg: Double?) -> Unit,
    charts: SetCharts? = null,
) {
    if (editable) {
        record.repsMismatch(settings)?.let { mismatch ->
            RepsCheckPanel(mismatch, onChoose = { reps -> onCorrect(reps, record.correctedWeightKg) })
        }
    }
    SetStatistics(record, settings)
    PauseBarsPanel(record, settings)
    SetMotionCharts(record, settings, charts)
    SetChartPanels(record, settings, showTrace = charts?.acceleration?.isDrawable != true)
    if (editable) SetCorrectionPanel(record, onCorrect)
}

@Composable
private fun SetStatistics(record: SetRecord, settings: TrackingSettingsStep) {
    val tiles = buildList<@Composable (Modifier) -> Unit> {
        val reps = record.effectiveReps
        if (settings.repCounting || record.correctedReps != null) {
            add { m ->
                StatTile(
                    "Powtórzenia",
                    reps?.toString() ?: "—",
                    m,
                    note = record.repsSourceNote(settings),
                    highlight = true,
                )
            }
        }
        record.effectiveWeightKg?.let { weight ->
            add { m -> StatTile("Ciężar", "${formatWeight(weight)} kg", m, note = if (record.isWeightCorrected) "poprawiony ręcznie" else "z planu") }
        }
        record.volumeKg?.let { volume -> add { m -> StatTile("Podniesiony ciężar", formatVolume(volume), m, note = "powtórzenia × ciężar") } }
        add { m -> StatTile("Czas serii", formatClock(record.durationMs), m) }
        record.pauses?.let { pauses ->
            add { m ->
                StatTile(
                    "Pauzy",
                    if (pauses.isEmpty()) "brak" else "${pauses.size}",
                    m,
                    note = if (pauses.isEmpty()) null else "łącznie ${formatPause(record.totalPauseMs ?: 0)}",
                )
            }
        }
        if (settings.movementDynamics || settings.symmetryTracking) {
            record.peakAccelerationMs2?.let { peak -> add { m -> StatTile("Maks. przyspieszenie", "${formatAcceleration(peak)} m/s²", m) } }
            for (direction in LiftDirection.entries) {
                val stats = record.velocityStats(direction)
                stats.mean?.let { mean ->
                    add { m ->
                        StatTile(
                            "Śr. prędkość ${direction.label}",
                            "${formatVelocity(mean)} m/s",
                            m,
                            note = stats.repsNote,
                            highlight = direction == LiftDirection.UP,
                        )
                    }
                }
                stats.peak?.let { peak -> add { m -> StatTile("Maks. prędkość ${direction.label}", "${formatVelocity(peak)} m/s", m) } }
            }
        }
        record.symmetry?.let { symmetry ->
            add { m ->
                StatTile(
                    "Średnia symetria",
                    symmetry.meanPercent?.let(::formatPercent) ?: "—",
                    m,
                    note = if (symmetry.reps.isEmpty()) "brak zmierzonych powtórzeń" else "z ${symmetry.reps.size} powtórzeń",
                    isTest = symmetry.isTestResult,
                )
            }
            symmetry.tilts().maxByOrNull { (_, tilt) -> tilt.tiltDegrees }?.let { (number, tilt) ->
                add { m ->
                    StatTile(
                        "Największy przechył",
                        formatCentimeters(tilt.heightDifferenceCm),
                        m,
                        note = "powt. $number · ${tiltRatingLabel(tilt.rating)}",
                        isTest = symmetry.isTestResult,
                    )
                }
            }
        }
    }
    StatGrid(tiles)
}

/** Length of every bottom pause, coloured by how far it was from the pause time of the plan. */
@Composable
private fun PauseBarsPanel(record: SetRecord, settings: TrackingSettingsStep) {
    if (!settings.pauseTracking) return
    val bars = record.pauseBars(settings.pauseThresholdMillis)
    if (bars.isEmpty()) return
    val series = PauseDeviation.entries.map { level ->
        ChartSeries(
            pauseDeviationLabel(level),
            bars.map { if (it.deviation == level) (it.durationMs ?: 0L) / 1000.0 else 0.0 },
            pauseDeviationColor(level),
        )
    }
    AppPanel {
        PanelTitle("Pauzy na dole", "Słupek n: pauza po n. powtórzeniu · w planie ${formatSeconds(settings.pauseThresholdMillis)} s")
        GimuBarChart(series = series, yUnit = "s", stacked = true, xLabels = bars.map { "${it.afterRep}" })
        ChartLegend(series.filter { s -> s.values.any { it > 0 } })
        bars.forEach { bar -> PauseBarText(bar) }
    }
}

@Composable
private fun PauseBarText(bar: PauseBar) {
    val duration = bar.durationMs
    val deviationMs = bar.deviationMs
    val deviation = bar.deviation
    if (duration == null || deviationMs == null || deviation == null) {
        Text("Po ${bar.afterRep}. powtórzeniu: brak zapisanej pauzy", color = Slate500, fontSize = 13.sp)
        return
    }
    val difference = if (deviation == PauseDeviation.CLOSE) "" else " (${if (deviationMs > 0) "+" else "−"}${formatPause(abs(deviationMs))})"
    Text(
        "Po ${bar.afterRep}. powtórzeniu: ${formatPause(duration)}$difference",
        color = if (deviation == PauseDeviation.CLOSE) Slate400 else pauseDeviationColor(deviation),
        fontSize = 13.sp,
    )
}

private fun pauseDeviationLabel(level: PauseDeviation): String = when (level) {
    PauseDeviation.CLOSE -> "Do 1 s od planu"
    PauseDeviation.NOTICEABLE -> "1–2 s od planu"
    PauseDeviation.LARGE -> "Ponad 2 s od planu"
}

private fun pauseDeviationColor(level: PauseDeviation): Color = when (level) {
    PauseDeviation.CLOSE -> ChartColors.Secondary
    PauseDeviation.NOTICEABLE -> ChartColors.Caution
    PauseDeviation.LARGE -> ChartColors.Warning
}

fun tiltRatingColor(rating: TiltRating): Color = when (rating) {
    TiltRating.LEVEL -> ChartColors.Secondary
    TiltRating.SLIGHT -> ChartColors.Caution
    TiltRating.UNEVEN -> ChartColors.Warning
}

/** Tilts of the repetitions with their numbers; empty in results of the older velocity comparison. */
private fun SymmetryRecord.tilts(): List<Pair<Int, RepetitionSymmetry>> = reps.mapNotNull { rep -> rep.tilt()?.let { rep.repNumber to it } }

@Composable
private fun SetMotionCharts(record: SetRecord, settings: TrackingSettingsStep, charts: SetCharts?) {
    if (!settings.movementDynamics && !settings.symmetryTracking) return
    val velocity = charts?.velocity?.takeIf { it.isDrawable }
    velocity?.let { MotionChartPanel("Prędkość sztangi", "Dodatnia w górę, ujemna w dół; dryf usunięty po każdym ruchu", it, "m/s") }
    charts?.acceleration?.takeIf { it.isDrawable }?.let { acceleration ->
        if (velocity == null) {
            Text("Brak wykresu prędkości: część ruchów tej serii nie została zmierzona.", color = Slate500, fontSize = 12.sp)
        }
        MotionChartPanel("Przyspieszenie sztangi", "W pionie, bez grawitacji", acceleration, "m/s²")
    }
    if (record.reps.count { rep -> LiftDirection.entries.any { rep.meanVelocity(it) != null } } >= 2) {
        val means = LiftDirection.entries.associateWith { direction -> record.reps.map { it.meanVelocity(direction) } }
        val peaks = LiftDirection.entries.associateWith { direction -> record.reps.map { it.peakVelocity(direction) } }
        AppPanel {
            PanelTitle("Średnia prędkość w powtórzeniach", velocityBarsSubtitle("Spadek pod koniec serii pokazuje zmęczenie", means))
            VelocityBars(means)
            ApproximateRepsNote(record.reps)
        }
        AppPanel {
            PanelTitle("Maksymalna prędkość w powtórzeniach", velocityBarsSubtitle("Najszybszy moment każdego ruchu", peaks))
            VelocityBars(peaks)
            ApproximateRepsNote(record.reps)
        }
    }
}

@Composable
private fun ApproximateRepsNote(reps: List<RepRecord>) {
    reps.approximateVelocityReps()?.let { Text("Przybliżona prędkość w powtórzeniach – $it", color = ChartColors.Caution, fontSize = 12.sp) }
}

/** Grouped bars of both directions; a missing measurement is drawn as 0, which the subtitle explains. */
@Composable
private fun VelocityBars(values: Map<LiftDirection, List<Double?>>) {
    val series = values.filterValues { list -> list.any { it != null } }.map { (direction, list) ->
        ChartSeries(direction.label.replaceFirstChar(Char::uppercase), list.map { it ?: 0.0 }, directionColor(direction))
    }
    GimuBarChart(series = series, yUnit = "m/s")
    if (series.size > 1) ChartLegend(series)
}

private fun velocityBarsSubtitle(text: String, values: Map<LiftDirection, List<Double?>>): String {
    val shown = values.values.filter { list -> list.any { it != null } }
    return if (shown.any { list -> list.any { it == null } }) "$text · 0 = brak pomiaru" else text
}

private fun directionColor(direction: LiftDirection): Color = when (direction) {
    LiftDirection.UP -> ChartColors.Primary
    LiftDirection.DOWN -> ChartColors.Right
}

@Composable
private fun MotionChartPanel(title: String, subtitle: String, chart: ChartData, unit: String) {
    val x = chart.timesMs.map { it / 1000.0 }
    val series = chart.series.map { item ->
        ChartSeries(
            chartLabel(item.key),
            item.values.map(Float::toDouble),
            chartColor(item.key),
            negativeColor = directionColor(LiftDirection.DOWN).takeIf { item.key == ChartKeys.VELOCITY },
        )
    }
    val approximate = velocitySegments(chart, x, chart.approximateRanges, "Przybliżona", ChartColors.Caution)
    val missing = velocitySegments(chart, x, chart.missingRanges, "Brak pomiaru", Slate500)
    val legend = if (chart.series.any { it.key == ChartKeys.VELOCITY }) {
        LiftDirection.entries.map { ChartSeries(it.label.replaceFirstChar(Char::uppercase), emptyList(), directionColor(it)) } +
            listOfNotNull(approximate.firstOrNull(), missing.firstOrNull()).map { it.copy(values = emptyList(), x = null) }
    } else {
        series.takeIf { it.size > 1 }.orEmpty()
    }
    val zoomHint = if ((x.lastOrNull() ?: 0.0) > TRACE_MIN_VISIBLE_SECONDS * 2) " · rozsuń palce, aby przybliżyć" else ""
    AppPanel {
        PanelTitle(title, subtitle + zoomHint)
        GimuLineChart(
            x = x,
            series = series + approximate + missing,
            yUnit = unit,
            xUnit = "s",
            minY = null,
            minVisibleX = TRACE_MIN_VISIBLE_SECONDS,
        )
        if (legend.isNotEmpty()) ChartLegend(legend)
        velocityQualityText(approximate.isNotEmpty(), missing.isNotEmpty())?.let { Text(it, color = Slate500, fontSize = 12.sp) }
    }
}

/** Parts of the velocity line in [ranges], drawn over it in [color]. */
private fun velocitySegments(chart: ChartData, x: List<Double>, ranges: List<ChartRange>, label: String, color: Color): List<ChartSeries> {
    val values = chart.valuesOf(ChartKeys.VELOCITY)?.map(Float::toDouble) ?: return emptyList()
    return ranges.mapNotNull(chart::pointsCovering).map { points -> ChartSeries(label, values.slice(points), color, x = x.slice(points)) }
}

private fun velocityQualityText(approximate: Boolean, missing: Boolean): String? = listOfNotNull(
    "Przybliżona: błąd modułu w tym ruchu był za duży do pełnej korekty albo moduł nie był jeszcze wypoziomowany po przerwie w danych."
        .takeIf { approximate },
    "Brak pomiaru: zabrakło danych z modułu albo przybliżenie dawało niemożliwe prędkości; linia jest wtedy na 0.".takeIf { missing },
).takeIf { it.isNotEmpty() }?.joinToString(" ")

private fun chartLabel(key: String): String = when (key) {
    ChartKeys.LEFT -> "Lewe"
    ChartKeys.RIGHT -> "Prawe"
    ChartKeys.VELOCITY -> "Prędkość"
    else -> "Przyspieszenie"
}

private fun chartColor(key: String): Color = when (key) {
    ChartKeys.LEFT -> ChartColors.Left
    ChartKeys.RIGHT -> ChartColors.Right
    else -> ChartColors.Primary
}

@Composable
private fun SetChartPanels(record: SetRecord, settings: TrackingSettingsStep, showTrace: Boolean) {
    val showsDynamics = settings.movementDynamics || settings.symmetryTracking
    record.trace?.takeIf { showTrace }?.let { trace ->
        val series = buildList {
            trace.left?.let { add(ChartSeries("Lewe", it.map(Float::toDouble), ChartColors.Left)) }
            trace.right?.let { add(ChartSeries("Prawe", it.map(Float::toDouble), ChartColors.Right)) }
            trace.combined?.let { add(ChartSeries("Przyspieszenie", it.map(Float::toDouble), ChartColors.Primary)) }
        }
        val length = series.minOfOrNull { it.values.size } ?: 0
        if (length >= MIN_TRACE_POINTS && showsDynamics) {
            val trimmed = series.map { it.copy(values = it.values.take(length)) }
            AppPanel {
                val durationSeconds = length * trace.intervalMs / 1000.0
                val zoomHint = if (durationSeconds > TRACE_MIN_VISIBLE_SECONDS * 2) " · rozsuń palce, aby przybliżyć" else ""
                PanelTitle("Przebieg przyspieszenia", "Maksimum w kolejnych ${trace.intervalMs} ms, bez grawitacji$zoomHint")
                GimuLineChart(
                    x = List(length) { it * trace.intervalMs / 1000.0 },
                    series = trimmed,
                    yUnit = "m/s²",
                    xUnit = "s",
                    minVisibleX = TRACE_MIN_VISIBLE_SECONDS,
                )
                if (trimmed.size > 1) ChartLegend(trimmed)
            }
        }
    }
    if (showsDynamics && record.reps.size >= 2) {
        AppPanel {
            PanelTitle("Szczytowe przyspieszenie powtórzeń", "Spadek pod koniec serii pokazuje zmęczenie")
            GimuBarChart(series = listOf(ChartSeries("Szczyt", record.reps.map { it.peakAccelerationMs2.toDouble() }, ChartColors.Primary)), yUnit = "m/s²")
        }
    }
    val tilts = record.symmetry?.tilts().orEmpty()
    if (tilts.isNotEmpty()) TiltBarsPanel(tilts, isTest = record.symmetry?.isTestResult == true)
    record.symmetry?.takeIf { it.reps.isNotEmpty() && tilts.isEmpty() }?.let { symmetry ->
        // Jeden słupek na powtórzenie, w kolorze strony przeważającej.
        val left = symmetry.reps.map { if (it.dominantSide == BodySide.LEFT) it.symmetryPercent.toDouble() else 0.0 }
        val right = symmetry.reps.map { if (it.dominantSide == BodySide.RIGHT) it.symmetryPercent.toDouble() else 0.0 }
        val even = symmetry.reps.map { if (it.dominantSide == null) it.symmetryPercent.toDouble() else 0.0 }
        val series = listOf(
            ChartSeries("Przewaga lewej", left, ChartColors.Left),
            ChartSeries("Przewaga prawej", right, ChartColors.Right),
            ChartSeries("Pełna symetria", even, ChartColors.Secondary),
        )
        AppPanel {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Symetria powtórzeń", color = Slate200, fontWeight = FontWeight.Bold)
                if (symmetry.isTestResult) TestBadge("WYNIK TESTOWY")
            }
            Text(
                "Średnia ${symmetry.meanPercent?.let(::formatPercent) ?: "—"} · 100 % = identycznie po obu stronach",
                color = Slate500,
                fontSize = 12.sp,
            )
            GimuBarChart(series = series, yUnit = "%", stacked = true, maxY = 100.0)
            ChartLegend(series.filter { s -> s.values.any { it > 0 } })
        }
    }
}

/** One bar per repetition: how much higher the higher end of the barbell was, in the colour of that end. */
@Composable
private fun TiltBarsPanel(tilts: List<Pair<Int, RepetitionSymmetry>>, isTest: Boolean) {
    val series = listOf(
        ChartSeries("Lewy koniec wyżej", tilts.map { (_, tilt) -> if (tilt.higherSide == BodySide.LEFT) tilt.heightDifferenceCm else 0.0 }, ChartColors.Left),
        ChartSeries("Prawy koniec wyżej", tilts.map { (_, tilt) -> if (tilt.higherSide == BodySide.RIGHT) tilt.heightDifferenceCm else 0.0 }, ChartColors.Right),
    )
    AppPanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Przechył sztangi w powtórzeniach", color = Slate200, fontWeight = FontWeight.Bold)
            if (isTest) TestBadge("WYNIK TESTOWY")
        }
        Text(
            "O ile wyżej był wyższy koniec · ${tiltThresholdsText()} · symetria to 100 % minus " +
                "${formatWeight(RepetitionSymmetry.PERCENT_PER_DEGREE)} punkty za każdy stopień",
            color = Slate500,
            fontSize = 12.sp,
        )
        GimuBarChart(series = series, yUnit = "cm", stacked = true, xLabels = tilts.map { "${it.first}" })
        ChartLegend(series.filter { s -> s.values.any { it > 0 } })
        tilts.forEach { (number, tilt) ->
            Text("Powt. $number: ${tiltText(tilt)} · ${tiltRatingLabel(tilt.rating)}", color = tiltRatingColor(tilt.rating), fontSize = 13.sp)
        }
    }
}

// Trzy wybory: liczba z planu, wykryta albo inna. Bez wyboru do wyników trafia liczba wykryta.
@Composable
private fun RepsCheckPanel(mismatch: RepsMismatch, onChoose: (reps: Int) -> Unit) {
    var custom by remember(mismatch) { mutableIntStateOf(mismatch.plannedReps) }
    AppPanel(borderColor = TestAccent.copy(alpha = 0.7f), contentSpacing = 12.dp) {
        PanelTitle(
            "Ile powtórzeń zrobiłeś?",
            "Wykryto ${mismatch.detectedReps}, a plan zakładał ${mismatch.plannedReps}. " +
                "Wybierz właściwą liczbę – bez wyboru do wyników trafi liczba wykryta.",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RepsChoiceButton(mismatch.plannedReps, "z planu", Modifier.weight(1f)) { onChoose(mismatch.plannedReps) }
            RepsChoiceButton(mismatch.detectedReps, "wykryte", Modifier.weight(1f)) { onChoose(mismatch.detectedReps) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Inna liczba", color = Slate400, fontSize = 13.sp, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { custom = (custom - 1).coerceAtLeast(0) }, enabled = custom > 0) { Text("−", fontSize = 18.sp) }
            Text(
                custom.toString(),
                color = Slate200,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 36.dp),
            )
            OutlinedButton(onClick = { custom = (custom + 1).coerceAtMost(MAX_REPS_INPUT) }, enabled = custom < MAX_REPS_INPUT) { Text("+", fontSize = 18.sp) }
            TextButton(onClick = { onChoose(custom) }) { Text("Zapisz", color = Cyan400, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun RepsChoiceButton(reps: Int, caption: String, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Cyan400.copy(alpha = 0.6f)),
        contentPadding = PaddingValues(vertical = 10.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(reps.toString(), color = Cyan400, fontSize = 24.sp, fontWeight = FontWeight.Black)
            Text(caption, color = Slate400, fontSize = 12.sp)
        }
    }
}

// Puste pole = brak korekty (zostaje wartość wykryta albo z planu).
@Composable
private fun SetCorrectionPanel(record: SetRecord, onCorrect: (reps: Int?, weightKg: Double?) -> Unit) {
    var repsText by remember(record) { mutableStateOf(record.correctedReps?.toString().orEmpty()) }
    var weightText by remember(record) { mutableStateOf(record.correctedWeightKg?.let(::formatWeight).orEmpty()) }
    val repsValue = repsText.toIntOrNull()
    val weightValue = weightText.replace(',', '.').toDoubleOrNull()
    val repsInvalid = repsText.isNotEmpty() && (repsValue == null || repsValue !in 0..MAX_REPS_INPUT)
    val weightInvalid = weightText.isNotEmpty() && (weightValue == null || weightValue !in 0.0..MAX_WEIGHT_INPUT)
    val changed = repsValue != record.correctedReps || weightValue != record.correctedWeightKg

    AppPanel(contentSpacing = 10.dp) {
        PanelTitle("Korekta serii", "Popraw, jeśli wykrycie się pomyliło albo ciężar był inny niż w planie. Puste pole = bez korekty.")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CorrectionField(
                label = "Powtórzenia",
                value = repsText,
                placeholder = (record.detectedReps ?: record.plannedReps)?.toString() ?: "—",
                isError = repsInvalid,
                keyboardType = KeyboardType.Number,
                onChange = { repsText = it.filter(Char::isDigit).take(3) },
                modifier = Modifier.weight(1f),
            )
            CorrectionField(
                label = "Ciężar (kg)",
                value = weightText,
                placeholder = record.plannedWeightKg?.let(::formatWeight) ?: "—",
                isError = weightInvalid,
                keyboardType = KeyboardType.Decimal,
                onChange = { input -> weightText = input.filter { it.isDigit() || it == ',' || it == '.' }.take(6) },
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { onCorrect(repsValue, weightValue) },
                enabled = changed && !repsInvalid && !weightInvalid,
            ) { Text("Zapisz korektę") }
            if (record.correctedReps != null || record.correctedWeightKg != null) {
                TextButton(onClick = { onCorrect(null, null) }) { Text("Przywróć wykryte", color = Slate400) }
            }
        }
    }
}

@Composable
private fun CorrectionField(
    label: String,
    value: String,
    placeholder: String,
    isError: Boolean,
    keyboardType: KeyboardType,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(label) },
        placeholder = { Text(placeholder, color = Slate500) },
        isError = isError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Cyan400,
            unfocusedBorderColor = Slate800,
            focusedTextColor = Slate200,
            unfocusedTextColor = Slate200,
            focusedLabelColor = Cyan400,
            unfocusedLabelColor = Slate400,
            cursorColor = Cyan400,
        ),
    )
}

@Composable
fun ExerciseTotalsContent(result: ExerciseResult, totals: ExerciseTotals) {
    val settings = result.template.settings
    val tiles = buildList<@Composable (Modifier) -> Unit> {
        add { m -> StatTile("Serie", "${totals.setCount}", m, note = "plan: ${setsCountLabel(result.template.plannedSets.size)}") }
        totals.totalReps?.let { reps -> add { m -> StatTile("Powtórzenia", "$reps", m, note = "łącznie, z korektami", highlight = true) } }
        totals.totalVolumeKg?.let { volume -> add { m -> StatTile("Podniesiony ciężar", formatVolume(volume), m, note = "suma powtórzeń × ciężar") } }
        add { m ->
            StatTile(
                "Czas ćwiczenia",
                formatClock(totals.exerciseDurationMs ?: totals.totalSetDurationMs),
                m,
                note = "w seriach ${formatClock(totals.totalSetDurationMs)}",
            )
        }
        if (settings.pauseTracking) {
            add { m -> StatTile("Pauzy", totals.totalPauseMs?.let(::formatPause) ?: "—", m, note = "łączny czas") }
        }
        if (settings.movementDynamics || settings.symmetryTracking) {
            for (direction in LiftDirection.entries) {
                val stats = result.velocityStats(direction)
                stats.mean?.let { mean ->
                    add { m ->
                        StatTile(
                            "Śr. prędkość ${direction.label}",
                            "${formatVelocity(mean)} m/s",
                            m,
                            note = stats.repsNote,
                            highlight = direction == LiftDirection.UP,
                        )
                    }
                }
                stats.peak?.let { peak -> add { m -> StatTile("Maks. prędkość ${direction.label}", "${formatVelocity(peak)} m/s", m) } }
            }
        }
        totals.maxAccelerationMs2?.let { peak -> add { m -> StatTile("Maks. przyspieszenie", "${formatAcceleration(peak)} m/s²", m) } }
        if (settings.symmetryTracking) {
            add { m ->
                StatTile(
                    "Średnia symetria",
                    totals.meanSymmetryPercent?.let(::formatPercent) ?: "—",
                    m,
                    note = "wszystkie powtórzenia",
                    isTest = totals.symmetryIsTest,
                )
            }
        }
    }
    StatGrid(tiles)
    ExerciseCharts(result)
}

@Composable
private fun ExerciseCharts(result: ExerciseResult) {
    val sets = result.sets
    if (sets.size < 2) return
    if (sets.any { it.effectiveReps != null }) {
        AppPanel {
            PanelTitle("Powtórzenia w seriach", "Z uwzględnieniem korekt")
            GimuBarChart(series = listOf(ChartSeries("Powtórzenia", sets.map { it.effectiveReps?.toDouble() ?: 0.0 }, ChartColors.Primary)), yUnit = "")
        }
    }
    val bySet = LiftDirection.entries.associateWith { direction -> sets.map { it.velocityStats(direction).mean } }
    if (bySet.values.any { list -> list.any { it != null } }) {
        AppPanel {
            PanelTitle("Średnia prędkość w seriach", velocityBarsSubtitle("Średnia z powtórzeń każdej serii", bySet))
            VelocityBars(bySet)
        }
    }
    if (sets.any { it.volumeKg != null }) {
        AppPanel {
            PanelTitle("Podniesiony ciężar w seriach", "Powtórzenia × ciężar")
            GimuBarChart(series = listOf(ChartSeries("Ciężar", sets.map { it.volumeKg ?: 0.0 }, ChartColors.Secondary)), yUnit = "kg")
        }
    }
    if (sets.any { it.symmetry?.meanPercent != null }) {
        AppPanel {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Średnia symetria w seriach", color = Slate200, fontWeight = FontWeight.Bold)
                if (sets.any { it.symmetry?.isTestResult == true }) TestBadge("WYNIK TESTOWY")
            }
            GimuBarChart(series = listOf(ChartSeries("Symetria", sets.map { it.symmetry?.meanPercent ?: 0.0 }, ChartColors.Right)), yUnit = "%", maxY = 100.0)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetListRow(record: SetRecord, settings: TrackingSettingsStep, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Slate900),
        border = BorderStroke(1.dp, Slate800),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Seria ${record.setNumber}", color = Slate200, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("${formatClock(record.durationMs)}  ›", color = Slate400, fontSize = 13.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                record.effectiveReps?.let { Text("$it powt.${if (record.isRepsCorrected) " (popr.)" else ""}", color = Cyan400, fontSize = 13.sp) }
                record.effectiveWeightKg?.let { Text("${formatWeight(it)} kg${if (record.isWeightCorrected) " (popr.)" else ""}", color = Slate200, fontSize = 13.sp) }
                record.volumeKg?.let { Text("= ${formatVolume(it)}", color = Slate400, fontSize = 13.sp) }
                if (settings.symmetryTracking) {
                    record.symmetry?.meanPercent?.let { Text("symetria ${formatPercent(it)}", color = Slate400, fontSize = 13.sp) }
                }
            }
            record.repsMismatch(settings)?.let { mismatch ->
                Text(
                    "Sprawdź powtórzenia: wykryto ${mismatch.detectedReps}, plan ${mismatch.plannedReps}",
                    color = TestAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

private const val MIN_TRACE_POINTS = 5
private const val TRACE_MIN_VISIBLE_SECONDS = 5.0
private const val MAX_REPS_INPUT = 999
private const val MAX_WEIGHT_INPUT = 999.0
