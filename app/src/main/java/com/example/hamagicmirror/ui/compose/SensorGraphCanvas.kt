package com.example.hamagicmirror.ui.compose

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hamagicmirror.ui.theme.LocalMonochromeMode
import com.example.hamagicmirror.ui.theme.MirrorColors
import com.example.hamagicmirror.ui.theme.MirrorTheme
import java.util.Locale

/**
 * Pure Compose replacement for SensorGraphView.
 * Static 24h sensor history line graph with 0% idle CPU usage.
 */
@Composable
fun SensorGraphCanvas(
    points: List<Float>,
    showMinMax: Boolean = true,
    modifier: Modifier = Modifier
) {
    val isMono = LocalMonochromeMode.current
    val lineColor = if (isMono) MirrorColors.TextPrimary else MirrorColors.ColorGraphLine
    val path = remember { Path() }
    val density = LocalDensity.current
    val labelTextSizePx = with(density) { 11.sp.toPx() }
    val labelPaint = remember(labelTextSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MirrorColors.TextMuted.toArgb()
            textSize = labelTextSizePx
        }
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val padTop = 14.dp.toPx()
        val padBottom = 14.dp.toPx()
        val plotH = (h - padTop - padBottom).coerceAtLeast(1f)
        val gridWidth = 1.dp.toPx()

        drawLine(
            color = MirrorColors.GraphGrid,
            start = Offset(0f, padTop),
            end = Offset(w, padTop),
            strokeWidth = gridWidth
        )
        drawLine(
            color = MirrorColors.GraphGrid,
            start = Offset(0f, h - padBottom),
            end = Offset(w, h - padBottom),
            strokeWidth = gridWidth
        )

        if (points.size < 2) return@Canvas

        var minVal = Float.MAX_VALUE
        var maxVal = -Float.MAX_VALUE
        for (v in points) {
            if (v < minVal) minVal = v
            if (v > maxVal) maxVal = v
        }
        val span = (maxVal - minVal).let { if (it < 1e-4f) 1f else it }

        if (showMinMax) {
            val canvas = drawContext.canvas.nativeCanvas
            canvas.drawText(formatGraphValue(maxVal), 0f, padTop - 3.dp.toPx(), labelPaint)
            canvas.drawText(formatGraphValue(minVal), 0f, h - 2.dp.toPx(), labelPaint)
        }

        path.reset()
        val dx = w / (points.size - 1)
        for (i in points.indices) {
            val x = i * dx
            val norm = (points[i] - minVal) / span
            val y = padTop + plotH * (1f - norm)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

private fun formatGraphValue(v: Float): String {
    return if (v == v.toInt().toFloat()) {
        v.toInt().toString()
    } else {
        String.format(Locale.GERMAN, "%.1f", v)
    }
}

@Preview(name = "Sensor Graph")
@Composable
private fun SensorGraphCanvasPreview() {
    MirrorTheme {
        SensorGraphCanvas(
            points = listOf(19.2f, 19.5f, 20.1f, 21.4f, 21.0f, 20.6f, 21.8f, 22.3f),
            showMinMax = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(100.dp)
                .background(MirrorColors.Background)
        )
    }
}
