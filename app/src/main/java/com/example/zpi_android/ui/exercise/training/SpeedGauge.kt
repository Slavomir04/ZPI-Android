package com.example.zpi_android.ui.exercise.training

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

/** Arc gauge (270°) filled in proportion to [value], with a scale, a peak marker and the value in the middle. */
@Composable
fun SpeedGauge(
    value: Float,
    maxValue: Float,
    unit: String,
    modifier: Modifier = Modifier,
    accent: Color = Cyan400,
    peakValue: Float? = null,
    caption: String? = null,
    valueText: String = "%.2f".format(value),
) {
    val fraction by animateFloatAsState(
        targetValue = (value / maxValue).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "speedGaugeFraction",
    )
    val textMeasurer = rememberTextMeasurer()
    val tickLabelStyle = TextStyle(color = Slate400, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    val tickLabelFormat = if (maxValue >= 10f) "%.0f" else "%.1f"

    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokeWidth = size.minDimension * 0.07f
            val radius = size.minDimension / 2f - strokeWidth / 2f - 6.dp.toPx()
            val arcTopLeft = Offset(center.x - radius, center.y - radius)
            val arcSize = Size(radius * 2f, radius * 2f)
            val arcStroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

            drawArc(Slate800, START_ANGLE, SWEEP_ANGLE, useCenter = false, topLeft = arcTopLeft, size = arcSize, style = arcStroke)
            if (fraction > 0f) {
                drawArc(accent, START_ANGLE, SWEEP_ANGLE * fraction, useCenter = false, topLeft = arcTopLeft, size = arcSize, style = arcStroke)
                drawCircle(Color.White, radius = strokeWidth * 0.22f, center = pointOnArc(radius, fraction))
            }

            val tickOuter = radius - strokeWidth
            val tickInner = tickOuter - strokeWidth * 0.5f
            val labelRadius = tickInner - strokeWidth * 0.9f
            for (i in 0..TICK_COUNT) {
                val tickFraction = i / TICK_COUNT.toFloat()
                drawLine(
                    color = if (tickFraction <= fraction) accent else Slate500,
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

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(valueText, color = Slate200, fontSize = 40.sp, fontWeight = FontWeight.Black)
            Text(unit, color = Slate400, fontSize = 14.sp)
            caption?.let { Text(it, color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** Point on a circle of [radius] at [fraction] of the arc; 0° is three o'clock, angles grow clockwise. */
private fun DrawScope.pointOnArc(radius: Float, fraction: Float): Offset {
    val angleRadians = Math.toRadians((START_ANGLE + SWEEP_ANGLE * fraction).toDouble())
    return Offset(
        x = center.x + radius * cos(angleRadians).toFloat(),
        y = center.y + radius * sin(angleRadians).toFloat(),
    )
}

private const val START_ANGLE = 135f
private const val SWEEP_ANGLE = 270f
private const val TICK_COUNT = 10
private const val LABEL_EVERY_N_TICKS = 2

@Preview(showBackground = true, backgroundColor = 0xFF0F172A, widthDp = 320)
@Composable
private fun SpeedGaugePreview() {
    ZpiandroidTheme {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SpeedGauge(value = 0.64f, maxValue = 1.5f, unit = "m/s", peakValue = 0.81f, caption = "↑ w górę", modifier = Modifier.fillMaxWidth(0.8f))
        }
    }
}
