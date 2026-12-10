package com.example.ARMeasure.ar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/** A top-down footprint. This view accepts no height coordinate or camera perspective. */
class FloorPlanView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private var corners: List<RoomAreaCalculator.FloorPoint> = emptyList()
    private var closed = false
    private var selectedWall = -1
    private var windows = emptyList<WindowMeasurementCalculator.Measurement>()
    fun setWindows(values: List<WindowMeasurementCalculator.Measurement>, wallIndex: Int) {
        windows = values.toList(); selectedWall = wallIndex; invalidate()
    }
    private val density = resources.displayMetrics.density
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(40, 125, 220)
        strokeWidth = 2f * density
        style = Paint.Style.STROKE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(40, 40, 125, 220)
    }
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(40, 125, 220)
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 12f * density
        color = Color.WHITE
        isFakeBoldText = true
    }
    private val emptyLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 12f * resources.displayMetrics.scaledDensity
        color = Color.rgb(81, 98, 93)
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(180, 193, 188)
        strokeWidth = density
        style = Paint.Style.STROKE
    }
    private val axisLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(81, 98, 93)
        textSize = 10f * density
    }

    fun setFloorPlan(points: List<RoomAreaCalculator.FloorPoint>, complete: Boolean) {
        corners = points.toList()
        closed = complete
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (corners.isEmpty()) {
            canvas.drawText(context.getString(com.example.ARMeasure.R.string.ar_plan_empty),
                width / 2f, height / 2f, emptyLabel)
            return
        }
        val minX = corners.minOf { it.x }
        val maxX = corners.maxOf { it.x }
        val minZ = corners.minOf { it.z }
        val maxZ = corners.maxOf { it.z }
        val padding = 20f * density
        val availableWidth = (width - 2f * padding).coerceAtLeast(1f)
        val availableHeight = (height - 2f * padding).coerceAtLeast(1f)
        // The same scale on both axes preserves the measured shape.
        val scale = minOf(availableWidth / (maxX - minX).coerceAtLeast(0.1),
            availableHeight / (maxZ - minZ).coerceAtLeast(0.1))
        val centerX = (minX + maxX) / 2.0
        val centerZ = (minZ + maxZ) / 2.0
        val screen = corners.map {
            Pair((width / 2.0 + (it.x - centerX) * scale).toFloat(),
                (height / 2.0 - (it.z - centerZ) * scale).toFloat())
        }
        // RoomCoordinates fixes the first corner at (0, 0); x goes right and z goes up.
        val origin = screen.first()
        canvas.drawLine(padding, origin.second, width - padding, origin.second, axisPaint)
        canvas.drawLine(origin.first, padding, origin.first, height - padding, axisPaint)
        canvas.drawText("+x", width - padding, origin.second - 4f * density, axisLabel)
        canvas.drawText("+z", origin.first + 4f * density, padding, axisLabel)
        val path = Path()
        screen.forEachIndexed { i, (x, y) ->
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        if (closed) {
            path.close()
            canvas.drawPath(path, fill)
        }
        canvas.drawPath(path, outline)
        if (closed) {
            screen.indices.forEach { i ->
                val a = screen[i]; val b = screen[(i + 1) % screen.size]
                axisLabel.textAlign = Paint.Align.CENTER
                canvas.drawText("벽 ${i + 1}", (a.first+b.first)/2f + 8*density,
                    (a.second+b.second)/2f - 8*density, axisLabel)
                if (i == selectedWall) {
                    val highlight = Paint(outline).apply { color=Color.rgb(235,145,35); strokeWidth=5*density }
                    canvas.drawLine(a.first,a.second,b.first,b.second,highlight)
                }
            }
            windows.forEachIndexed { index, w ->
                fun pos(v: WindowMeasurementCalculator.Corner) = Pair(
                    (width/2.0+(v.x-centerX)*scale).toFloat(),
                    (height/2.0-(v.z-centerZ)*scale).toFloat())
                val a = pos(w.corners[0]); val b = pos(w.corners[1])
                val highlight = Paint(outline).apply { color=Color.rgb(15,155,115); strokeWidth=6*density }
                canvas.drawLine(a.first,a.second,b.first,b.second,highlight)
                canvas.drawText("창문 ${index+1}",(a.first+b.first)/2f,(a.second+b.second)/2f+14*density,axisLabel)
            }
            axisLabel.textAlign=Paint.Align.LEFT
        }
        screen.forEachIndexed { i, (x, y) ->
            canvas.drawCircle(x, y, 10f * density, marker)
            canvas.drawText((i + 1).toString(), x,
                y - (label.ascent() + label.descent()) / 2f, label)
        }
    }
}
