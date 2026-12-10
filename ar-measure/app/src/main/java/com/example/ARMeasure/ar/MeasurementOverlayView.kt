package com.example.ARMeasure.ar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

class MeasurementOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    data class ScreenPoint(val x: Float, val y: Float)
    // Null entries retain the number of off-camera or untracked corners.
    private var points: List<ScreenPoint?> = emptyList()
    private var closed = false
    private var labels: List<String>? = null
    private var showBoundary = true
    private val density = resources.displayMetrics.density
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(80, 170, 255)
        strokeWidth = 2.5f * density
        style = Paint.Style.STROKE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(45, 80, 170, 255)
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(40, 125, 220)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 1.5f * density
        style = Paint.Style.STROKE
    }
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    fun setMeasurement(corners: List<ScreenPoint?>, isClosed: Boolean, showBoundary: Boolean = true, pointLabels: List<String>? = null) {
        points = corners.toList()
        labels = pointLabels?.toList()
        closed = isClosed
        this.showBoundary = showBoundary
        invalidate()
    }
    fun clearMeasurement() = setMeasurement(emptyList(), false)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (showBoundary && closed && points.size == 4 && points.all { it != null }) {
            val path = Path()
            points.forEachIndexed { index, point ->
                point ?: return@forEachIndexed
                if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
            }
            path.close()
            canvas.drawPath(path, fillPaint)
        }
        val edgeCount = if (!showBoundary) 0 else if (closed) points.size else (points.size - 1).coerceAtLeast(0)
        for (i in 0 until edgeCount) {
            val a = points[i] ?: continue
            val b = points[(i + 1) % points.size] ?: continue
            canvas.drawLine(a.x, a.y, b.x, b.y, linePaint)
        }
        points.forEachIndexed { index, point ->
            point ?: return@forEachIndexed
            canvas.drawCircle(point.x, point.y, 13f * density, markerPaint)
            canvas.drawCircle(point.x, point.y, 13f * density, ringPaint)
            val baseline = point.y - (numberPaint.ascent() + numberPaint.descent()) / 2f
            canvas.drawText(labels?.getOrNull(index) ?: (index + 1).toString(), point.x, baseline, numberPaint)
        }
    }
}
