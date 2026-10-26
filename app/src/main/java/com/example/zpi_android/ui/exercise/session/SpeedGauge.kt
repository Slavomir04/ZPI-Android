package com.example.zpi_android.ui.exercise.session

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.ZpiandroidTheme
import kotlin.math.cos
import kotlin.math.sin

/**
 * Wskaźnik w stylu „speed testu”: łuk 270° wypełniany proporcjonalnie do wartości,
 * podziałka z opisami, kropka na końcu wypełnienia, znacznik maksimum i liczba na środku.
 *
 * Rysowany na Canvas – Compose nie ma gotowego komponentu tego typu.
 */
@Composable
fun SpeedGauge(
    value: Float,
    maxValue: Float,
    unit: String,
    modifier: Modifier = Modifier,
    peakValue: Float? = null,
    valueFormatter: (Float) -> String = { "%.2f".format(it) },
) {
    // Płynne przejście między kolejnymi próbkami (dane przychodzą co ~50 ms).
    val fraction by animateFloatAsState(
        targetValue = (value / maxValue).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "speedGaugeFraction",
    )
    val textMeasurer = rememberTextMeasurer()
    val tickLabelStyle = TextStyle(color = Slate400, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    // Przy dużej skali (np. 0–15) opisy bez części ułamkowej, przy małej (0–2) z jednym miejscem.
    val tickLabelFormat = if (maxValue >= 10f) "%.0f" else "%.1f"

    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokeWidth = size.minDimension * 0.07f
            val edgePadding = 6.dp.toPx()
            val radius = size.minDimension / 2f - strokeWidth / 2f - edgePadding
            val arcTopLeft = Offset(center.x - radius, center.y - radius)
            val arcSize = Size(radius * 2f, radius * 2f)
            val arcStroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

            // 1. Tło łuku.
            drawArc(
                color = Slate800,
                startAngle = START_ANGLE,
                sweepAngle = SWEEP_ANGLE,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = arcStroke,
            )

            // 2. Wypełnienie proporcjonalne do wartości + jasna kropka na jego końcu.
            if (fraction > 0f) {
                drawArc(
                    color = Cyan400,
                    startAngle = START_ANGLE,
                    sweepAngle = SWEEP_ANGLE * fraction,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = arcStroke,
                )
                drawCircle(color = Color.White, radius = strokeWidth * 0.22f, center = pointOnArc(radius, fraction))
            }

            // 3. Podziałka wewnątrz łuku i opisy co drugą kreskę.
            val tickOuter = radius - strokeWidth
            val tickInner = tickOuter - strokeWidth * 0.5f
            val labelRadius = tickInner - strokeWidth * 0.9f
            for (i in 0..TICK_COUNT) {
                val tickFraction = i / TICK_COUNT.toFloat()
                drawLine(
                    color = if (tickFraction <= fraction) Cyan400 else Slate500,
                    start = pointOnArc(tickInner, tickFraction),
                    end = pointOnArc(tickOuter, tickFraction),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                if (i % LABEL_EVERY_N_TICKS == 0) {
                    val layout = textMeasurer.measure(tickLabelFormat.format(maxValue * tickFraction), tickLabelStyle)
                    val anchor = pointOnArc(labelRadius, tickFraction)
                    drawText(layout, topLeft = Offset(anchor.x - layout.size.width / 2f, anchor.y - layout.size.height / 2f))
                }
            }

            // 4. Znacznik najwyższej wartości w serii.
            if (peakValue != null && peakValue > 0f) {
                val peakFraction = (peakValue / maxValue).coerceIn(0f, 1f)
                drawLine(
                    color = Slate200,
                    start = pointOnArc(radius - strokeWidth / 2f - 2.dp.toPx(), peakFraction),
                    end = pointOnArc(radius + strokeWidth / 2f + 2.dp.toPx(), peakFraction),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }

        // Liczba na środku wskaźnika.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(valueFormatter(value), color = Slate200, fontSize = 40.sp, fontWeight = FontWeight.Black)
            Text(unit, color = Slate400, fontSize = 14.sp)
        }
    }
}

/** Punkt na okręgu o promieniu [radius] odpowiadający [fraction] (0..1) zakresu łuku. 0° = godzina 3, kąty rosną zgodnie ze wskazówkami zegara. */
private fun DrawScope.pointOnArc(radius: Float, fraction: Float): Offset {
    val angleRadians = Math.toRadians((START_ANGLE + SWEEP_ANGLE * fraction).toDouble())
    return Offset(
        x = center.x + radius * cos(angleRadians).toFloat(),
        y = center.y + radius * sin(angleRadians).toFloat(),
    )
}

private const val START_ANGLE = 135f   // lewy dolny róg
private const val SWEEP_ANGLE = 270f   // do prawego dolnego rogu
private const val TICK_COUNT = 10
private const val LABEL_EVERY_N_TICKS = 2

@Preview(showBackground = true, backgroundColor = 0xFF0F172A, widthDp = 320)
@Composable
private fun SpeedGaugePreview() {
    ZpiandroidTheme {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SpeedGauge(value = 4.7f, maxValue = 15f, unit = "m/s²", peakValue = 6.8f, valueFormatter = { "%.1f".format(it) }, modifier = Modifier.fillMaxWidth(0.9f))
        }
    }
}
