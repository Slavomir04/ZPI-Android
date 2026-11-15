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
import androidx.compose.material3.HorizontalDivider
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
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTotals
import com.example.zpi_android.domain.exercise.SetCharts
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.ui.common.charts.ChartColors
import com.example.zpi_android.ui.common.charts.ChartLegend
import com.example.zpi_android.ui.common.charts.ChartSeries
import com.example.zpi_android.ui.common.charts.GimuBarChart
import com.example.zpi_android.ui.common.charts.GimuLineChart
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.exercise.dominantSideLabel
import com.example.zpi_android.ui.exercise.formatAcceleration
import com.example.zpi_android.ui.exercise.formatVelocity
import com.example.zpi_android.ui.exercise.formatClock
import com.example.zpi_android.ui.exercise.formatPause
import com.example.zpi_android.ui.exercise.formatPercent
import com.example.zpi_android.ui.exercise.formatVolume
import com.example.zpi_android.ui.exercise.formatWeight
import com.example.zpi_android.ui.exercise.setsCountLabel
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950

/*
 * Wspólne elementy podsumowania serii i ćwiczenia, używane po serii w treningu oraz w podsumowaniu ćwiczenia.
 * Jedna implementacja, żeby oba miejsca zawsze pokazywały to samo.
 * Pokazywane jest tylko to, co szablon mierzył (pole `null` w SetRecord oznacza „nie mierzono”).
 * Wyniki symetrii z modułu testowego zawsze mają oznaczenie „TEST”.
 */

private val TestAccent = Color(0xFFFBBF24)

/** Kafelek z jedną statystyką. */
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

/** Kafelki po dwa w rzędzie, o równej wysokości. */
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

/** Żółta etykieta danych, które nie są pomiarem: TEST, WYNIK TESTOWY, SYMULACJA, DEV. */
@Composable
fun TestBadge(text: String = "TEST") {
    Surface(color = TestAccent.copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp)) {
        Text(text, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), color = TestAccent, fontSize = 9.sp, fontWeight = FontWeight.Black)
    }
}

// ---------------------------------------------------------------------------------------------
// Podsumowanie serii
// ---------------------------------------------------------------------------------------------

/**
 * Pełne podsumowanie jednej serii: statystyki, wykresy i (opcjonalnie) korekta.
 * @param editable czy pokazać panel korekty powtórzeń i ciężaru
 */
@Composable
fun SetSummaryContent(
    record: SetRecord,
    settings: TrackingSettingsStep,
    editable: Boolean,
    onCorrect: (reps: Int?, weightKg: Double?) -> Unit,
    charts: SetCharts? = null,
) {
    // Najpierw pytanie o powtórzenia, jeśli wykrycie różni się od planu – zanim użytkownik przejdzie dalej.
    if (editable) {
        record.repsMismatch(settings)?.let { mismatch ->
            RepsCheckPanel(mismatch, onChoose = { reps -> onCorrect(reps, record.correctedWeightKg) })
        }
    }
    SetStatistics(record, settings)
    SetChartPanels(record, settings, charts)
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
        record.meanConcentricVelocityMs?.let { mean ->
            add { m -> StatTile("Śr. prędkość w górę", "${formatVelocity(mean)} m/s", m, note = "średnia z powtórzeń", highlight = true) }
        }
        record.peakVelocityMs?.let { peak -> add { m -> StatTile("Maks. prędkość", "${formatVelocity(peak)} m/s", m) } }
        if (settings.movementDynamics || settings.symmetryTracking) {
            record.peakAccelerationMs2?.let { peak -> add { m -> StatTile("Maks. przyspieszenie", "${formatAcceleration(peak)} m/s²", m) } }
        }
        if (record.connectionGaps.isNotEmpty()) {
            add { m -> StatTile("Przerwy w połączeniu", "${record.connectionGaps.size}", m, note = connectionGapsNote(record)) }
        }
        record.symmetry?.let { symmetry ->
            add { m ->
                StatTile(
                    "Średnia symetria",
                    symmetry.meanPercent?.let(::formatPercent) ?: "—",
                    m,
                    note = if (symmetry.reps.isEmpty()) "brak sparowanych powtórzeń" else "z ${symmetry.reps.size} powtórzeń",
                    isTest = symmetry.isTestResult,
                )
            }
        }
    }
    StatGrid(tiles)
}

/**
 * Prędkość serii: przebieg prędkości pionowej (ze znakiem: w górę / w dół) i średnia prędkość w górę
 * kolejnych powtórzeń – jej spadek w serii to klasyczna miara zmęczenia w treningu opartym na prędkości.
 */
@Composable
private fun VelocityCharts(record: SetRecord, chart: ChartData?) {
    val velocity = chart?.takeIf { it.isDrawable }?.valuesOf(ChartKeys.VELOCITY)
    if (chart != null && velocity != null) {
        AppPanel {
            PanelTitle("Przebieg prędkości", "Prędkość pionowa: powyżej zera w górę, poniżej w dół${zoomHint(chart)}")
            GimuLineChart(
                x = chart.timesMs.map { it / 1000.0 },
                series = listOf(ChartSeries("Prędkość", velocity.map(Float::toDouble), ChartColors.Primary)),
                yUnit = "m/s",
                xUnit = "s",
                minY = null,
                minVisibleX = TRACE_MIN_VISIBLE_SECONDS,
            )
        }
    } else record.velocityTrace?.takeIf { it.values.size >= MIN_TRACE_POINTS }?.let { trace ->
        // Starsze wyniki: przebieg co stały odstęp zapisany w wyniku serii.
        AppPanel {
            val durationSeconds = trace.values.size * trace.intervalMs / 1000.0
            val zoomHint = if (durationSeconds > TRACE_MIN_VISIBLE_SECONDS * 2) " · rozsuń palce, aby przybliżyć" else ""
            PanelTitle("Przebieg prędkości", "Prędkość pionowa: powyżej zera w górę, poniżej w dół$zoomHint")
            GimuLineChart(
                x = List(trace.values.size) { it * trace.intervalMs / 1000.0 },
                series = listOf(ChartSeries("Prędkość", trace.values.map(Float::toDouble), ChartColors.Primary)),
                yUnit = "m/s",
                xUnit = "s",
                minY = null,
                minVisibleX = TRACE_MIN_VISIBLE_SECONDS,
            )
        }
    }
    val repMeans = record.reps.map { it.meanConcentricVelocityMs }
    if (record.reps.size >= 2 && repMeans.any { it != null }) {
        AppPanel {
            PanelTitle("Średnia prędkość w górę powtórzeń", "Spadek pod koniec serii pokazuje zmęczenie")
            GimuBarChart(
                series = listOf(ChartSeries("Prędkość", repMeans.map { it?.toDouble() ?: 0.0 }, ChartColors.Primary)),
                yUnit = "m/s",
            )
        }
    }
}

/** Przyspieszenie z wykresów w DATA (punkty uproszczone, wspólna oś czasu dla lewej i prawej strony). */
@Composable
private fun AccelerationChart(chart: ChartData, settings: TrackingSettingsStep) {
    if (!(settings.movementDynamics || settings.symmetryTracking)) return
    val series = buildList {
        chart.valuesOf(ChartKeys.LEFT)?.let { add(ChartSeries("Lewe", it.map(Float::toDouble), ChartColors.Left)) }
        chart.valuesOf(ChartKeys.RIGHT)?.let { add(ChartSeries("Prawe", it.map(Float::toDouble), ChartColors.Right)) }
        chart.valuesOf(ChartKeys.COMBINED)?.let { add(ChartSeries("Przyspieszenie", it.map(Float::toDouble), ChartColors.Primary)) }
    }
    if (series.isEmpty()) return
    AppPanel {
        PanelTitle("Przebieg przyspieszenia", "Bez grawitacji, szczyty zachowane${zoomHint(chart)}")
        GimuLineChart(
            x = chart.timesMs.map { it / 1000.0 },
            series = series,
            yUnit = "m/s²",
            xUnit = "s",
            minVisibleX = TRACE_MIN_VISIBLE_SECONDS,
        )
        if (series.size > 1) ChartLegend(series)
    }
}

/** Podpowiedź o przybliżaniu, gdy wykres jest dłuższy niż dwa minimalne okna. */
private fun zoomHint(chart: ChartData): String {
    val durationSeconds = (chart.timesMs.lastOrNull() ?: 0) / 1000.0
    return if (durationSeconds > TRACE_MIN_VISIBLE_SECONDS * 2) " · rozsuń palce, aby przybliżyć" else ""
}

/** „łącznie 6 s · moduł nie wrócił” – pomiary z tych fragmentów serii są niepełne. */
private fun connectionGapsNote(record: SetRecord): String {
    val totalMs = record.connectionGaps.sumOf { it.durationMs }
    val notRestored = record.connectionGaps.any { !it.restored }
    return "łącznie ${formatPause(totalMs)}" + if (notRestored) " · moduł nie wrócił" else ""
}

@Composable
private fun SetChartPanels(record: SetRecord, settings: TrackingSettingsStep, charts: SetCharts?) {
    VelocityCharts(record, charts?.velocity)
    // Przebieg przyspieszenia – gdy mierzona była dynamika (także w trybie symetrii: Lewe/Prawe).
    val acceleration = charts?.acceleration?.takeIf { it.isDrawable }
    if (acceleration != null) {
        AccelerationChart(acceleration, settings)
    } else record.trace?.let { trace ->
        // Starsze wyniki: przebieg co stały odstęp zapisany w wyniku serii.
        val series = buildList {
            trace.left?.let { add(ChartSeries("Lewe", it.map(Float::toDouble), ChartColors.Left)) }
            trace.right?.let { add(ChartSeries("Prawe", it.map(Float::toDouble), ChartColors.Right)) }
            trace.combined?.let { add(ChartSeries("Przyspieszenie", it.map(Float::toDouble), ChartColors.Primary)) }
        }
        val length = series.minOfOrNull { it.values.size } ?: 0
        if (length >= MIN_TRACE_POINTS && (settings.movementDynamics || settings.symmetryTracking)) {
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
    // Szczyt każdego powtórzenia – spadek pod koniec serii pokazuje zmęczenie.
    if ((settings.movementDynamics || settings.symmetryTracking) && record.reps.size >= 2) {
        AppPanel {
            PanelTitle("Szczytowe przyspieszenie powtórzeń", "Kolejne powtórzenia w serii")
            GimuBarChart(series = listOf(ChartSeries("Szczyt", record.reps.map { it.peakAccelerationMs2.toDouble() }, ChartColors.Primary)), yUnit = "m/s²")
        }
    }
    // Symetria powtórzeń: słupek w kolorze strony przeważającej.
    record.symmetry?.takeIf { it.reps.isNotEmpty() }?.let { symmetry ->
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

/**
 * „Ile powtórzeń zrobiłeś?” – gdy wykrycie różni się od planu. Trzy wybory: liczba z planu, wykryta albo inna.
 * Każdy wybór zapisuje się jako korekta (correctedReps), więc w danych widać, że użytkownik zdecydował.
 * Bez wyboru do wyników trafia liczba wykryta – panel tylko pyta, niczego nie zmienia sam.
 */
@Composable
private fun RepsCheckPanel(mismatch: RepsMismatch, onChoose: (reps: Int) -> Unit) {
    // Licznik „innej liczby” startuje od planu; kluczowany różnicą, więc po zmianie serii zaczyna od nowa.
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

/** Korekta powtórzeń i ciężaru. Puste pole = brak korekty (wartość wykryta / z planu). */
@Composable
private fun SetCorrectionPanel(record: SetRecord, onCorrect: (reps: Int?, weightKg: Double?) -> Unit) {
    // Stan pól tekstowych jest lokalny – kluczowany rekordem, więc po zapisie wraca do zapisanych wartości.
    var repsText by remember(record) { mutableStateOf(record.correctedReps?.toString().orEmpty()) }
    var weightText by remember(record) { mutableStateOf(record.correctedWeightKg?.let(::formatWeight).orEmpty()) }
    val repsValue = repsText.toIntOrNull()
    val weightValue = weightText.replace(',', '.').toDoubleOrNull()
    val repsInvalid = repsText.isNotEmpty() && (repsValue == null || repsValue !in 0..999)
    val weightInvalid = weightText.isNotEmpty() && (weightValue == null || weightValue !in 0.0..999.0)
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

// ---------------------------------------------------------------------------------------------
// Podsumowanie ćwiczenia
// ---------------------------------------------------------------------------------------------

/** Statystyki i wykresy całego ćwiczenia; pokazuje tylko wartości mierzone przez szablon. */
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
        totals.meanConcentricVelocityMs?.let { mean ->
            add { m -> StatTile("Śr. prędkość w górę", "${formatVelocity(mean.toFloat())} m/s", m, note = "wszystkie powtórzenia") }
        }
        totals.maxVelocityMs?.let { peak -> add { m -> StatTile("Maks. prędkość", "${formatVelocity(peak)} m/s", m) } }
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
    val reps = sets.map { it.effectiveReps?.toDouble() ?: 0.0 }
    if (sets.any { it.effectiveReps != null }) {
        AppPanel {
            PanelTitle("Powtórzenia w seriach", "Z uwzględnieniem korekt")
            GimuBarChart(series = listOf(ChartSeries("Powtórzenia", reps, ChartColors.Primary)), yUnit = "")
        }
    }
    if (sets.any { it.meanConcentricVelocityMs != null }) {
        AppPanel {
            PanelTitle("Średnia prędkość w górę w seriach", "Średnia z powtórzeń każdej serii")
            GimuBarChart(
                series = listOf(ChartSeries("Prędkość", sets.map { it.meanConcentricVelocityMs?.toDouble() ?: 0.0 }, ChartColors.Primary)),
                yUnit = "m/s",
            )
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

/** Wiersz serii na liście w podsumowaniu ćwiczenia – otwiera szczegóły serii. */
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
                record.meanConcentricVelocityMs?.let { Text("śr. ${formatVelocity(it)} m/s", color = Slate400, fontSize = 13.sp) }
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

/** Opis wyniku symetrii jednego powtórzenia, np. „92 % · przewaga prawej”. */
fun repSymmetryText(percent: Int, side: BodySide?): String = "$percent % · ${dominantSideLabel(side)}"

private const val MIN_TRACE_POINTS = 5

/** Górna granica liczby powtórzeń w korekcie – taka sama jak walidacja w ViewModelach (0–999). */
private const val MAX_REPS_INPUT = 999

/** Największe przybliżenie przebiegu: na szerokości karty widać co najmniej tyle sekund. */
private const val TRACE_MIN_VISIBLE_SECONDS = 5.0

@Composable
internal fun SectionDivider() = HorizontalDivider(color = Slate800)
