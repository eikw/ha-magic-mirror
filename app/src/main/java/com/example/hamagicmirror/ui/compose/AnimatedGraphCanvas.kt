package com.example.hamagicmirror.ui.compose

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.hamagicmirror.ui.theme.MirrorColors
import com.example.hamagicmirror.ui.theme.MirrorTheme
import kotlin.math.PI
import kotlin.math.sin

/**
 * Pure Compose replacement for AnimatedGraphView.
 * Runs a 2600ms linear infinite phase animation only while composed.
 */
@Composable
fun AnimatedGraphCanvas(
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "animatedGraph")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "graphPhase"
    )

    val primaryPath = remember { Path() }
    val secondaryPath = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val midY = h * 0.5f
        val amp = h * 0.34f

        drawLine(
            color = MirrorColors.GraphGrid,
            start = Offset(0f, midY),
            end = Offset(w, midY),
            strokeWidth = 1.dp.toPx()
        )

        primaryPath.reset()
        secondaryPath.reset()

        val steps = 72
        val dx = w / steps
        val twoPi = (2f * PI).toFloat()
        for (i in 0..steps) {
            val x = i * dx
            val t = (i.toFloat() / steps) * twoPi
            val y1 = midY - (sin(t * 2f - phase) * 0.65f + sin(t * 3f + phase * 0.5f) * 0.35f) * amp
            val y2 = midY - sin(t * 1.5f - phase + 1.2f) * (amp * 0.55f)
            if (i == 0) {
                primaryPath.moveTo(x, y1)
                secondaryPath.moveTo(x, y2)
            } else {
                primaryPath.lineTo(x, y1)
                secondaryPath.lineTo(x, y2)
            }
        }

        drawPath(
            path = secondaryPath,
            color = MirrorColors.TextMuted,
            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
        )
        drawPath(
            path = primaryPath,
            color = MirrorColors.TextPrimary,
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

@Preview(name = "Animated Graph")
@Composable
private fun AnimatedGraphCanvasPreview() {
    MirrorTheme {
        AnimatedGraphCanvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .background(MirrorColors.Background)
        )
    }
}
