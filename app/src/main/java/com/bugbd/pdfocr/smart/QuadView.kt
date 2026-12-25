package com.bugbd.pdfocr.smart

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/** Draws the found page over the camera preview, which fits the picture inside this view. */
class QuadView @JvmOverloads constructor(context: Context, attributes: AttributeSet? = null) : View(context, attributes) {
    private var corners: List<Float>? = null
    private var ratio = 0.75f
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3300E5FF }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * resources.displayMetrics.density
        color = Color.parseColor("#00E5FF")
    }

    /** [ratio] is the width of the camera picture divided by its height. */
    fun show(found: List<Float>?, ratio: Float) {
        corners = found
        this.ratio = ratio
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val c = corners ?: return
        val w = minOf(width.toFloat(), height * ratio)
        val h = w / ratio
        val left = (width - w) / 2
        val top = (height - h) / 2
        path.reset()
        path.moveTo(left + c[0] * w, top + c[1] * h)
        for (i in 1..3) path.lineTo(left + c[i * 2] * w, top + c[i * 2 + 1] * h)
        path.close()
        canvas.drawPath(path, fill)
        canvas.drawPath(path, line)
    }
}
