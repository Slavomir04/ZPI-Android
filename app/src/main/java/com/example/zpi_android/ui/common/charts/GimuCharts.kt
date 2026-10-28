package com.example.zpi_android.ui.common.charts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Red400
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.VicoZoomState
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModel
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.ColumnCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberFadingEdges
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.VicoTheme
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.min

/*
 * Jedyne miejsce w aplikacji, które zna bibliotekę Vico.
 *
 * Ekrany przekazują proste listy liczb (ChartSeries) – nie muszą wiedzieć nic o modelach, warstwach
 * ani osiach Vico. Zmiana biblioteki albo wyglądu wykresów = zmiana tylko tego pliku.
 *
 * Modele budujemy synchronicznie (CartesianChartModel), a nie przez CartesianChartModelProducer:
 * nasze dane są gotowe w chwili rysowania (podsumowanie serii, historia), a taki model działa też
 * w podglądzie Android Studio. Producer jest potrzebny dopiero przy danych zmieniających się w locie.
 *
 * Przewijanie i przybliżanie:
 * - wykres liniowy z [GimuLineChart] `minVisibleX` startuje z całym przebiegiem na szerokości karty;
 *   rozsunięcie dwóch palców przybliża (do `minVisibleX` jednostek osi X), a przesunięcie palcem w poziomie
 *   przewija wzdłuż osi czasu,
 * - wykres słupkowy przewija się sam, gdy słupki nie mieszczą się na szerokości (np. 30 powtórzeń);
 *   kilka słupków nadal rozciąga się na całą kartę,
 * - ruch palcem w pionie zawsze przewija ekran – wykres przejmuje tylko gesty poziome i szczypanie.
 */

/** Jedna seria danych na wykresie, np. „Lewe” albo „Powtórzenia”. */
data class ChartSeries(
    /** Nazwa serii w legendzie. */
    val label: String,
    /** Kolejne wartości serii (w jednostce osi Y). */
    val values: List<Double>,
    /** Kolor serii. */
    val color: Color,
)

/** Kolory serii używane w całej aplikacji. Lewe/Prawe takie same jak na ekranie przygotowania. */
object ChartColors {
    /** Lewa strona. */
    val Left = Cyan400
    /** Prawa strona. */
    val Right = Color(0xFFA78BFA)
    /** Główna seria wykresu. */
    val Primary = Cyan400
    /** Druga seria wykresu. */
    val Secondary = Color(0xFF34D399)
    /** Wartości ostrzegawcze. */
    val Warning = Red400
}

/**
 * Wykres liniowy – przebieg w czasie (np. przyspieszenie w serii).
 * @param x wspólne wartości osi X dla wszystkich serii (np. czas w sekundach), rosnące
 * @param minVisibleX najmniejszy zakres osi X widoczny po maksymalnym przybliżeniu (np. 5 s);
 *   `null` = bez przybliżania i przewijania – cały przebieg zawsze mieści się na szerokości
 */
@Composable
fun GimuLineChart(
    x: List<Double>,
    series: List<ChartSeries>,
    yUnit: String,
    modifier: Modifier = Modifier,
    xUnit: String = "",
    minY: Double? = 0.0,
    maxY: Double? = null,
    minVisibleX: Double? = null,
    height: Dp = DEFAULT_HEIGHT,
) {
    val visible = series.filter { it.values.isNotEmpty() && it.values.size == x.size }
    if (x.isEmpty() || visible.isEmpty()) {
        NoChartData(modifier, height)
        return
    }
    val model = remember(x, visible) {
        CartesianChartModel(LineCartesianLayerModel.build { visible.forEach { series(x, it.values) } })
    }
    val rangeProvider = remember(minY, maxY) { CartesianLayerRangeProvider.fixed(minY = minY, maxY = maxY) }
    val zoomable = minVisibleX != null
    ProvideVicoTheme(gimuVicoTheme()) {
        CartesianChartHost(
            chart = rememberCartesianChart(
                rememberLineCartesianLayer(
                    lineProvider = LineCartesianLayer.LineProvider.series(
                        visible.map { item ->
                            LineCartesianLayer.rememberLine(fill = LineCartesianLayer.LineFill.single(Fill(item.color)), areaFill = null)
                        },
                    ),
                    rangeProvider = rangeProvider,
                ),
                startAxis = VerticalAxis.rememberStart(valueFormatter = rememberDecimalFormatter(yUnit)),
                bottomAxis = HorizontalAxis.rememberBottom(
                    valueFormatter = rememberDecimalFormatter(xUnit, decimals = 0),
                    // Etykiety co okrągłą wartość (1, 2, 5, 10, 20 s…), dobraną do bieżącego przybliżenia.
                    itemPlacer = remember { RoundIntervalItemPlacer(minInterval = 1.0) },
                ),
                // Wyblaknięte krawędzie pokazują, że z danej strony jest jeszcze dalsza część wykresu.
                fadingEdges = if (zoomable) rememberFadingEdges(width = FADING_EDGE_WIDTH) else null,
            ),
            model = model,
            modifier = modifier.fillMaxWidth().height(height),
            scrollState = rememberVicoScrollState(scrollEnabled = zoomable),
            zoomState = rememberFitToWidthZoomState(minVisibleX),
        )
    }
}

/**
 * Wykres słupkowy – wartości dla kolejnych pozycji (powtórzenia, serie, dni).
 * Pozycje są numerowane od 1, zgodnie z tym, jak użytkownik liczy serie i powtórzenia.
 * Gdy słupki nie mieszczą się na szerokości karty, wykres przewija się w poziomie (bez przybliżania).
 * @param xLabels własne podpisy kolejnych słupków (np. daty „12.10”); `null` = numery 1, 2, 3…
 * @param stacked `true` = słupki serii nakładają się w stos (np. symetria: jedna seria na stronę dominującą,
 *   w każdym powtórzeniu niezerowa jest tylko jedna z nich)
 */
@Composable
fun GimuBarChart(
    series: List<ChartSeries>,
    yUnit: String,
    modifier: Modifier = Modifier,
    stacked: Boolean = false,
    minY: Double? = 0.0,
    maxY: Double? = null,
    xLabels: List<String>? = null,
    height: Dp = DEFAULT_HEIGHT,
) {
    val visible = series.filter { it.values.isNotEmpty() }
    if (visible.isEmpty()) {
        NoChartData(modifier, height)
        return
    }
    val model = remember(visible) {
        CartesianChartModel(
            ColumnCartesianLayerModel.build {
                visible.forEach { item -> series(x = item.values.indices.map { it + 1 }, y = item.values) }
            },
        )
    }
    val rangeProvider = remember(minY, maxY) { CartesianLayerRangeProvider.fixed(minY = minY, maxY = maxY) }
    ProvideVicoTheme(gimuVicoTheme()) {
        CartesianChartHost(
            chart = rememberCartesianChart(
                rememberColumnCartesianLayer(
                    columnProvider = ColumnCartesianLayer.ColumnProvider.series(
                        visible.map { item ->
                            rememberLineComponent(
                                fill = Fill(item.color),
                                thickness = BAR_THICKNESS,
                                shape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp),
                            )
                        },
                    ),
                    columnCollectionSpacing = BAR_SPACING,
                    mergeMode = { if (stacked) ColumnCartesianLayer.MergeMode.Stacked else ColumnCartesianLayer.MergeMode.Grouped() },
                    rangeProvider = rangeProvider,
                ),
                startAxis = VerticalAxis.rememberStart(valueFormatter = rememberDecimalFormatter(yUnit)),
                bottomAxis = HorizontalAxis.rememberBottom(
                    valueFormatter = if (xLabels == null) rememberDecimalFormatter("", decimals = 0) else rememberLabelFormatter(xLabels),
                ),
                fadingEdges = rememberFadingEdges(width = FADING_EDGE_WIDTH),
            ),
            model = model,
            modifier = modifier.fillMaxWidth().height(height),
            // Zoom 1 = słupki o stałej szerokości; gdy jest ich mało – rozciągnięte na całą kartę (Zoom.Content).
            scrollState = rememberVicoScrollState(scrollEnabled = true),
            zoomState = rememberVicoZoomState(zoomEnabled = false),
        )
    }
}

/** Legenda pod wykresem: kolorowy kwadrat + nazwa serii. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartLegend(series: List<ChartSeries>, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        series.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(10.dp).background(item.color, RoundedCornerShape(2.dp)))
                Text(item.label, color = Slate400, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun NoChartData(modifier: Modifier, height: Dp) {
    Box(modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
        Text("Brak danych do wykresu", color = Slate500, fontSize = 12.sp)
    }
}

/**
 * Stan przybliżenia „cały przebieg na start”: minimum = wszystko widoczne, maksimum = [minVisibleX] jednostek osi X.
 * Obiekty [Zoom] muszą być zapamiętane – są kluczami stanu, nowy obiekt przy każdej rekompozycji zerowałby przybliżenie.
 */
@Composable
private fun rememberFitToWidthZoomState(minVisibleX: Double?): VicoZoomState {
    val maxZoom = remember(minVisibleX) {
        if (minVisibleX == null) Zoom.Content else Zoom.max(Zoom.x(minVisibleX), Zoom.Content)
    }
    return rememberVicoZoomState(
        zoomEnabled = minVisibleX != null,
        initialZoom = Zoom.Content,
        minZoom = Zoom.Content,
        maxZoom = maxZoom,
    )
}

/**
 * Etykiety osi X w okrągłych odstępach (1, 2, 5, 10, 20… jednostek), najgęściej jak się da bez nachodzenia na siebie.
 *
 * Domyślny układ Vico przy gęstych danych (punkt co 0,1 s) rozrzedza etykiety o dowolną krotność kroku, więc
 * wychodzą wartości typu 0, 37, 74 s, a ostatnia bywa ucięta („9…”). Tu odstęp liczymy z bieżącej szerokości
 * jednostki osi (zależnej od przybliżenia) i pomijamy etykiety, które nie zmieściłyby się przy krawędzi.
 * Pozostałe decyzje (marginesy, pomiar etykiet) zostawiamy standardowemu układowi `aligned()`.
 */
private class RoundIntervalItemPlacer(
    private val minInterval: Double,
) : HorizontalAxis.ItemPlacer by HorizontalAxis.ItemPlacer.aligned() {

    override fun getLabelValues(
        context: CartesianDrawingContext,
        visibleXRange: ClosedFloatingPointRange<Double>,
        fullXRange: ClosedFloatingPointRange<Double>,
        maxLabelWidth: Float,
    ): List<Double> {
        val ranges = context.ranges
        val pixelsPerUnit = context.layerDimensions.xSpacing / ranges.xStep
        if (pixelsPerUnit <= 0.0 || pixelsPerUnit.isNaN()) return listOf(ranges.minX)
        val labelWidthUnits = maxLabelWidth / pixelsPerUnit
        val interval = roundLabelInterval(max(max(minInterval, ranges.xStep), labelWidthUnits * LABEL_GAP_FACTOR))
        val halfLabel = labelWidthUnits / 2
        return labelValuesBetween(
            // Jedna etykieta zapasu z każdej strony – częściowo widoczne etykiety przy przewijaniu.
            from = max(ranges.minX, visibleXRange.start - interval),
            to = min(ranges.maxX, visibleXRange.endInclusive + interval),
            interval = interval,
        ).filter { value -> value - fullXRange.start >= halfLabel && fullXRange.endInclusive - value >= halfLabel }
    }
}

/** Format liczb na osiach: separator dziesiętny z języka telefonu (jak w kafelkach) i jednostka („4,5 m/s²”). */
@Composable
private fun rememberDecimalFormatter(unit: String, decimals: Int = 1): CartesianValueFormatter {
    val separator = deviceDecimalSeparator()
    return remember(unit, decimals, separator) {
        CartesianValueFormatter.decimal(decimalCount = decimals, decimalSeparator = separator, suffix = if (unit.isEmpty()) "" else " $unit")
    }
}

/**
 * Podpisy słupków z listy: słupek o numerze n (od 1) dostaje `labels[n - 1]`.
 * Vico nie przyjmuje pustych podpisów (rzuca wyjątek), więc brakujący zastępujemy numerem.
 */
@Composable
private fun rememberLabelFormatter(labels: List<String>): CartesianValueFormatter = remember(labels) {
    CartesianValueFormatter { _, value, _ ->
        val position = value.roundToInt()
        labels.getOrNull(position - 1)?.takeIf { it.isNotBlank() } ?: position.toString()
    }
}

/** Ciemny motyw wykresów zgodny z kartami aplikacji. */
@Composable
private fun gimuVicoTheme(): VicoTheme = remember {
    VicoTheme(
        candlestickCartesianLayerColors = VicoTheme.CandlestickCartesianLayerColors(
            bullish = ChartColors.Secondary,
            neutral = Slate400,
            bearish = ChartColors.Warning,
        ),
        columnCartesianLayerColors = listOf(ChartColors.Primary, ChartColors.Right, ChartColors.Secondary),
        lineColor = Slate800,
        textColor = Slate400,
    )
}

private val DEFAULT_HEIGHT = 200.dp
private val BAR_THICKNESS = 12.dp
private val BAR_SPACING = 10.dp
private val FADING_EDGE_WIDTH = 24.dp

/** Odstęp między etykietami osi X = co najmniej 1,3 × szerokość etykiety. */
private const val LABEL_GAP_FACTOR = 1.3

// ---------------------------------------------------------------------------------------------
// Podgląd
// ---------------------------------------------------------------------------------------------

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 720)
@Composable
private fun GimuChartsPreview() {
    val time = (0..1000).map { it * 0.1 }
    val left = ChartSeries("Lewe", time.map { t -> 4.0 * kotlin.math.abs(kotlin.math.sin(t * 1.6)) }, ChartColors.Left)
    val right = ChartSeries("Prawe", time.map { t -> 3.4 * kotlin.math.abs(kotlin.math.sin(t * 1.6 - 0.2)) }, ChartColors.Right)
    val peaks = ChartSeries("Szczyt", (1..31).map { 5.0 - it * 0.05 }, ChartColors.Primary)
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AppPanel {
            PanelTitle("Przebieg przyspieszenia (podgląd)", "100 s danych przykładowych – rozsuń palce, aby przybliżyć")
            GimuLineChart(x = time, series = listOf(left, right), yUnit = "m/s²", xUnit = "s", minVisibleX = 5.0)
            ChartLegend(listOf(left, right))
        }
        AppPanel {
            PanelTitle("31 powtórzeń (podgląd)", "Słupki przewijają się w poziomie")
            GimuBarChart(series = listOf(peaks), yUnit = "m/s²")
        }
    }
}
