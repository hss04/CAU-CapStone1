package com.example.ARMeasure.ar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import java.util.Locale

/** Selected wall seen from inside. The floor is zero; window height is retained. */
class WindowElevationView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null,
    style: Int = 0) : View(context, attrs, style) {
    private var wall: WindowMeasurementCalculator.Wall? = null
    private var window: WindowMeasurementCalculator.Measurement? = null
    private var draft = emptyList<WindowMeasurementCalculator.Point3>()
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun setWindow(selected: WindowMeasurementCalculator.Wall?, value: WindowMeasurementCalculator.Measurement?,
        points: List<WindowMeasurementCalculator.Point3> = emptyList()) {
        wall = selected; window = value; draft = points.toList(); invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = wall ?: return
        val current = window
        val padding = 28f * density
        val baseY = height - 25f * density
        val maxHeight = maxOf(2.5, (current?.topHeightMeters ?: draft.maxOfOrNull { it.y } ?: 0.0) + 0.4)
        val scale = minOf((width-2*padding).coerceAtLeast(1f) / w.length,
            (height-45*density).coerceAtLeast(1f) / maxHeight)
        val start = ((width - w.length * scale) / 2.0).toFloat()
        fun screenX(p: WindowMeasurementCalculator.Point3): Float {
            val d = w.along(p)
            val fromLeft = if (w.leftToRightSign > 0) d else w.length-d
            return (start+fromLeft*scale).toFloat()
        }
        fun screenY(p: WindowMeasurementCalculator.Point3) = (baseY-p.y*scale).toFloat()
        paint.color = Color.rgb(120,145,135); paint.strokeWidth = 2*density; paint.style = Paint.Style.STROKE
        canvas.drawLine(start, baseY, (start+w.length*scale).toFloat(), baseY, paint)
        paint.style = Paint.Style.FILL; paint.textSize = 10*density
        canvas.drawText("바닥 y=0", start, height-5*density, paint)
        val points = current?.corners?.map { it.point() } ?: draft.drop(1)
        if (current != null) {
            val left = screenX(points[0]); val right = screenX(points[1])
            val top = screenY(points[3]); val bottom = screenY(points[0])
            paint.color = Color.argb(50,30,155,115); canvas.drawRect(left,top,right,bottom,paint)
            paint.style = Paint.Style.STROKE; paint.color = Color.rgb(20,130,95); canvas.drawRect(left,top,right,bottom,paint)
            canvas.drawLine(left-8*density, baseY, left-8*density, bottom, paint)
            paint.style = Paint.Style.FILL; paint.textSize = 10*density; paint.textAlign = Paint.Align.CENTER
            canvas.drawText(String.format(Locale.US,"폭 %.3f m",current.widthMeters),(left+right)/2f,top-7*density,paint)
            canvas.drawText(String.format(Locale.US,"높이 %.3f m",current.heightMeters),(left+right)/2f,(top+bottom)/2f,paint)
            canvas.drawText(String.format(Locale.US,"하단 %.3f m",current.sillHeightMeters),(left+right)/2f,baseY-4*density,paint)
            paint.textAlign = Paint.Align.LEFT
        } else if (points.size >= 2) {
            paint.color = Color.rgb(20,130,95); paint.strokeWidth = 2*density
            for (i in 0 until points.size-1) canvas.drawLine(screenX(points[i]),screenY(points[i]),screenX(points[i+1]),screenY(points[i+1]),paint)
        }
        points.forEachIndexed { i,v ->
            paint.style = Paint.Style.FILL; paint.color=Color.rgb(20,130,95)
            canvas.drawCircle(screenX(v),screenY(v),8*density,paint)
            paint.textAlign=Paint.Align.CENTER; paint.textSize=9*density; paint.color=Color.WHITE
            canvas.drawText(i.toString(),screenX(v),screenY(v)-(paint.ascent()+paint.descent())/2,paint)
            paint.textAlign=Paint.Align.LEFT
        }
    }
}
