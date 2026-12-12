package com.example.zpi_android.ui.exercise.training

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.zpi_android.ui.common.charts.ChartColors
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate500
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate950
import com.example.zpi_android.ui.theme.ZpiandroidTheme

/**
 * Spirit level of the barbell: the bubble stands in the middle while the barbell is level and moves towards its
 * higher end.
 * @param offset bubble position from -1 (left end) to 1 (right end), see [levelOffset]
 * @param active false greys the bubble out while there is no result
 * @param marks positions of short marks, on the same scale as [offset]
 */
@Composable
fun SpiritLevel(offset: Float, active: Boolean, modifier: Modifier = Modifier, marks: List<Float> = emptyList()) {
    val position by animateFloatAsState(offset.coerceIn(-1f, 1f), animationSpec = tween(BUBBLE_ANIMATION_MS), label = "levelBubble")
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(LEVEL_HEIGHT)
            .clip(RoundedCornerShape(LEVEL_HEIGHT / 2))
            .background(Slate950)
            .border(1.dp, Slate800, RoundedCornerShape(LEVEL_HEIGHT / 2)),
    ) {
        val travel = (maxWidth - BUBBLE_SIZE) / 2
        Text("L", color = ChartColors.Left, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp))
        Text("P", color = ChartColors.Right, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp))
        Box(Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(Slate500))
        for (mark in marks) {
            Box(Modifier.align(Alignment.Center).offset(x = travel * mark).width(1.dp).fillMaxHeight(MARK_HEIGHT).background(Slate500))
        }
        Box(
            Modifier
                .align(Alignment.Center)
                .offset(x = travel * position)
                .size(BUBBLE_SIZE)
                .clip(CircleShape)
                .background(if (active) Cyan400.copy(alpha = 0.85f) else Slate800),
        )
    }
}

private val LEVEL_HEIGHT = 36.dp
private val BUBBLE_SIZE = 26.dp
private const val MARK_HEIGHT = 0.5f
private const val BUBBLE_ANIMATION_MS = 400

@Preview
@Composable
private fun SpiritLevelPreview() {
    ZpiandroidTheme {
        Column(Modifier.background(Slate950).padding(16.dp)) {
            SpiritLevel(offset = 0f, active = false)
            SpiritLevel(offset = -0.45f, active = true, modifier = Modifier.padding(top = 12.dp), marks = LEVEL_MARKS)
            SpiritLevel(offset = 1f, active = true, modifier = Modifier.padding(top = 12.dp))
        }
    }
}
