package com.bugbd.pdfocr.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.google.android.material.color.MaterialColors
import kotlin.math.hypot

/** The page with four draggable corners. Corners are fractions of the shown image. */
class CropView @JvmOverloads constructor(context: Context, attributes: AttributeSet? = null) : View(context, attributes) {
    private val density = resources.displayMetrics.density
    private val inset = 16 * density
    private var bitmap: Bitmap? = null
    private val image = RectF()
    private var dragged = -1
    var corners = FULL_PAGE.toFloatArray()
        private set

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        color = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.CYAN)
    }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = line.color }
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val path = Path()

    fun show(page: Bitmap, points: List<Float>) {
        bitmap = page
        corners = points.toFloatArray()
        place()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = place()

    private fun place() {
        val page = bitmap ?: return
        val scale = minOf((width - inset * 2) / page.width, (height - inset * 2) / page.height)
        val w = page.width * scale
        val h = page.height * scale
        image.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
    }

    private fun x(i: Int) = image.left + corners[i * 2] * image.width()
    private fun y(i: Int) = image.top + corners[i * 2 + 1] * image.height()

    override fun onDraw(canvas: Canvas) {
        val page = bitmap ?: return
        canvas.drawBitmap(page, null, image, picture)
        path.reset()
        path.moveTo(x(0), y(0))
        for (i in 1..3) path.lineTo(x(i), y(i))
        path.close()
        canvas.drawPath(path, line)
        for (i in 0..3) canvas.drawCircle(x(i), y(i), 10 * density, handle)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragged = (0..3).minBy { hypot(event.x - x(it), event.y - y(it)) }
                if (hypot(event.x - x(dragged), event.y - y(dragged)) > 48 * density) dragged = -1
                if (dragged >= 0) parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (dragged >= 0 && image.width() > 0) {
                val moved = corners.copyOf()
                moved[dragged * 2] = ((event.x - image.left) / image.width()).coerceIn(0f, 1f)
                moved[dragged * 2 + 1] = ((event.y - image.top) / image.height()).coerceIn(0f, 1f)
                // A corner may not cross over the others.
                if (isConvex(moved.toList())) {
                    corners = moved
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragged = -1
        }
        return true
    }
}
