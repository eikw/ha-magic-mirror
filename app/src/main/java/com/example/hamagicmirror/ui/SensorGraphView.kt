package com.example.hamagicmirror.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import java.util.Locale

/**
 * Lightweight, static 24h sensor history graph view with 0% idle CPU usage.
 * Redraws only when new data points arrive.
 */
class SensorGraphView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val gridPaint = Paint().apply {
        color = Color.parseColor("#2A2A2A")
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#666666")
        textSize = sp(11f)
    }

    private val path = Path()
    private var points: List<Float> = emptyList()
    private var showMinMax: Boolean = true

    fun setPoints(newPoints: List<Float>) {
        points = newPoints
        invalidate()
    }

    fun setShowMinMax(show: Boolean) {
        if (showMinMax != show) {
            showMinMax = show
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val padTop = dp(14f)
        val padBottom = dp(14f)
        val plotH = (h - padTop - padBottom).coerceAtLeast(1f)

        canvas.drawLine(0f, padTop, w, padTop, gridPaint)
        canvas.drawLine(0f, h - padBottom, w, h - padBottom, gridPaint)

        if (points.size < 2) return

        var minVal = Float.MAX_VALUE
        var maxVal = -Float.MAX_VALUE
        for (v in points) {
            if (v < minVal) minVal = v
            if (v > maxVal) maxVal = v
        }
        val span = (maxVal - minVal).let { if (it < 1e-4f) 1f else it }

        if (showMinMax) {
            canvas.drawText(formatVal(maxVal), 0f, padTop - dp(3f), labelPaint)
            canvas.drawText(formatVal(minVal), 0f, h - dp(2f), labelPaint)
        }

        path.reset()
        val dx = w / (points.size - 1)
        for (i in points.indices) {
            val x = i * dx
            val norm = (points[i] - minVal) / span
            val y = padTop + plotH * (1f - norm)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, linePaint)
    }

    private fun formatVal(v: Float): String {
        return if (v == v.toInt().toFloat()) {
            v.toInt().toString()
        } else {
            String.format(Locale.GERMAN, "%.1f", v)
        }
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
}
