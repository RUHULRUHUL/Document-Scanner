package com.bugbd.pdfocr.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/** The page with a brush: rub over a mark to remove it. Points are fractions of the shown image. */
class EraseView @JvmOverloads constructor(context: Context, attributes: AttributeSet? = null) : View(context, attributes) {
    private val density = resources.displayMetrics.density
    private var bitmap: Bitmap? = null
    private val image = RectF()
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FF5252 }

    /** x, y and radius of each touch of the brush, the radius as a share of the image width. */
    val dabs = mutableListOf<Float>()
    private val strokes = mutableListOf<Int>()

    fun show(page: Bitmap) {
        bitmap = page
        place()
        invalidate()
    }

    fun clear() {
        dabs.clear()
        strokes.clear()
        invalidate()
    }

    /** Takes back the last stroke. */
    fun undo() {
        val start = strokes.removeLastOrNull() ?: return
        while (dabs.size > start) dabs.removeAt(dabs.lastIndex)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = place()

    private fun place() {
        val page = bitmap ?: return
        val scale = minOf(width.toFloat() / page.width, height.toFloat() / page.height)
        val w = page.width * scale
        val h = page.height * scale
        image.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
    }

    override fun onDraw(canvas: Canvas) {
        val page = bitmap ?: return
        canvas.drawBitmap(page, null, image, picture)
        for (i in dabs.indices step 3) {
            canvas.drawCircle(
                image.left + dabs[i] * image.width(), image.top + dabs[i + 1] * image.height(),
                dabs[i + 2] * image.width(), brush
            )
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (image.width() <= 0) return false
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE) return true
        if (!image.contains(event.x, event.y)) return true
        parent.requestDisallowInterceptTouchEvent(true)
        if (action == MotionEvent.ACTION_DOWN) strokes.add(dabs.size)
        val x = (event.x - image.left) / image.width()
        val y = (event.y - image.top) / image.height()
        val radius = 12 * density
        val n = dabs.size
        // Keep dabs a little apart so a slow finger does not pile up thousands.
        if (action == MotionEvent.ACTION_DOWN || n < 3 ||
            hypot((x - dabs[n - 3]) * image.width(), (y - dabs[n - 2]) * image.height()) > radius / 2
        ) {
            dabs.add(x)
            dabs.add(y)
            dabs.add(radius / image.width())
            invalidate()
        }
        return true
    }
}
