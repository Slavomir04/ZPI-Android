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

// Jedyne miejsce w aplikacji, które zna Vico – ekrany przekazują tylko listy liczb (ChartSeries).
data class ChartSeries(
    val label: String,
    val values: List<Double>,
    val color: Color,
    /** Color of the line below zero, e.g. velocity downwards; null draws the whole line in [color]. */
    val negativeColor: Color? = null,
    /** Own x values of a line chart series drawn over a part of the chart; null uses the x of the chart. */
    val x: List<Double>? = null,
)

object ChartColors {
    val Left = Cyan400
    val Right = Color(0xFFA78BFA)
    val Primary = Cyan400
    val Secondary = Color(0xFF34D399)
    val Caution = Color(0xFFFBBF24)
    val Warning = Red400
}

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
    val visible = series.filter { it.values.isNotEmpty() && it.values.size == (it.x ?: x).size }
    if (x.isEmpty() || visible.isEmpty()) {
        NoChartData(modifier, height)
        return
    }
    val model = remember(x, visible) {
        CartesianChartModel(LineCartesianLayerModel.build { visible.forEach { series(it.x ?: x, it.values) } })
    }
    val rangeProvider = remember(minY, maxY) { CartesianLayerRangeProvider.fixed(minY = minY, maxY = maxY) }
    val zoomable = minVisibleX != null
    ProvideVicoTheme(gimuVicoTheme()) {
        CartesianChartHost(
            chart = rememberCartesianChart(
                rememberLineCartesianLayer(
                    lineProvider = LineCartesianLayer.LineProvider.series(
                        visible.map { item ->
                            val fill = item.negativeColor?.let { LineCartesianLayer.LineFill.double(Fill(item.color), Fill(it)) }
                                ?: LineCartesianLayer.LineFill.single(Fill(item.color))
                            LineCartesianLayer.rememberLine(fill = fill, areaFill = null)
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

// Domyślny układ Vico przy gęstych danych daje etykiety typu 0, 37, 74 s – tu odstępy są okrągłe (1, 2, 5, 10…).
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

@Composable
private fun rememberDecimalFormatter(unit: String, decimals: Int = 1): CartesianValueFormatter {
    val separator = deviceDecimalSeparator()
    return remember(unit, decimals, separator) {
        CartesianValueFormatter.decimal(decimalCount = decimals, decimalSeparator = separator, suffix = if (unit.isEmpty()) "" else " $unit")
    }
}

@Composable
private fun rememberLabelFormatter(labels: List<String>): CartesianValueFormatter = remember(labels) {
    CartesianValueFormatter { _, value, _ ->
        val position = value.roundToInt()
        labels.getOrNull(position - 1)?.takeIf { it.isNotBlank() } ?: position.toString()
    }
}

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

private const val LABEL_GAP_FACTOR = 1.3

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
