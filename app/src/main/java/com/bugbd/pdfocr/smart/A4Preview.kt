package com.bugbd.pdfocr.smart

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.bugbd.pdfocr.R

/** A small A4 page showing where the sides of a card will be, drawn to scale. */
class A4Preview @JvmOverloads constructor(context: Context, attributes: AttributeSet? = null) : View(context, attributes) {
    var card = CardSize.BANK_CARD
        set(value) {
            field = value
            invalidate()
        }

    var vertical = false
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        // Pixels for each millimetre of paper.
        val mm = minOf((width - 2 * density) / A4_WIDTH_MM, (height - 2 * density) / A4_HEIGHT_MM)
        val left = (width - A4_WIDTH_MM * mm) / 2
        val top = (height - A4_HEIGHT_MM * mm) / 2
        // The page is white in either theme, as paper is.
        val page = RectF(left, top, left + A4_WIDTH_MM * mm, top + A4_HEIGHT_MM * mm)
        fill(canvas, page, Color.WHITE, 2 * density)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.color = 0xFFB0BEC5.toInt()
        canvas.drawRoundRect(page, 2 * density, 2 * density, paint)

        val widthMm = if (vertical) card.heightMm else card.widthMm
        val heightMm = if (vertical) card.widthMm else card.heightMm
        val w = widthMm * mm
        val h = heightMm * mm
        var y = top + (A4_HEIGHT_MM - card.sides * heightMm - (card.sides - 1) * CARD_GAP_MM) / 2 * mm
        val x = left + (A4_WIDTH_MM * mm - w) / 2
        for (side in 0 until card.sides) {
            fill(canvas, RectF(x, y, x + w, y + h), 0xFFE3F2FD.toInt(), 3 * mm)
            // A photo and two lines of writing, enough to read as an identity card.
            fill(canvas, RectF(x + w * 0.07f, y + h * 0.18f, x + w * 0.32f, y + h * 0.68f), 0xFF90A4AE.toInt(), mm)
            fill(canvas, RectF(x + w * 0.40f, y + h * 0.24f, x + w * 0.90f, y + h * 0.33f), 0xFF90A4AE.toInt(), mm)
            fill(canvas, RectF(x + w * 0.40f, y + h * 0.45f, x + w * 0.76f, y + h * 0.54f), 0xFFB0BEC5.toInt(), mm)
            paint.color = 0xFF37474F.toInt()
            paint.textSize = minOf(w, h) * 0.15f
            paint.textAlign = Paint.Align.CENTER
            val name = context.getString(if (side == 0) R.string.side_front else R.string.side_back)
            canvas.drawText(name, x + w / 2, y + h * 0.90f, paint)
            y += h + CARD_GAP_MM * mm
        }
    }

    private fun fill(canvas: Canvas, box: RectF, color: Int, corner: Float) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawRoundRect(box, corner, corner, paint)
    }
}
