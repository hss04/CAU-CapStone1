package com.example.ARMeasure.ar

import android.content.Context
import android.util.AttributeSet
import android.widget.ScrollView

/** Long coordinate lists scroll without pushing the placement/completion controls off screen. */
class MeasurementResultScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ScrollView(context, attrs, defStyleAttr) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxHeight = (resources.displayMetrics.heightPixels * 0.34f).toInt().coerceAtLeast(1)
        val offeredHeight = MeasureSpec.getSize(heightMeasureSpec)
        val limit = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED)
            maxHeight else minOf(maxHeight, offeredHeight)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
    }
}
