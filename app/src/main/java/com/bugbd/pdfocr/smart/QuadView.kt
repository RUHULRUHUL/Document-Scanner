package com.bugbd.pdfocr.smart

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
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

    private var cardRatio: Float? = null
    private var target: Float? = null
    private var turning: ValueAnimator? = null
    private var label = ""
    private var spread: Boolean? = null
    private var leftName = ""
    private var rightName = ""
    private val density = resources.displayMetrics.density
    private val shade = Paint().apply { color = 0x99000000.toInt() }
    private val bracket = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4 * density
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }
    private val fold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        color = Color.WHITE
        pathEffect = DashPathEffect(floatArrayOf(12 * density, 8 * density), 0f)
    }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 14 * resources.displayMetrics.scaledDensity
        typeface = Typeface.DEFAULT_BOLD
    }

    /** Shows the box for a card of this width over height, named by [label]; null takes it away. */
    fun guide(ratio: Float?, label: String = "") {
        this.label = label
        if (ratio != target) {
            target = ratio
            turning?.cancel()
            val from = cardRatio
            // The box eases from one shape to the other, so it is clear what changed.
            turning = if (from == null || ratio == null) null else ValueAnimator.ofFloat(from, ratio).apply {
                duration = TURN_MILLIS
                addUpdateListener {
                    cardRatio = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
            if (turning == null) cardRatio = ratio
        }
        invalidate()
    }

    /**
     * Frames a book: [two] facing pages with the fold marked across the middle, one page, or null for
     * no frame. The phone is held sideways over an open book, so its page names are turned to suit.
     */
    fun book(two: Boolean?, left: String = "", right: String = "") {
        spread = two
        leftName = left
        rightName = right
        invalidate()
    }

    /** [ratio] is the width of the camera picture divided by its height. */
    fun show(found: List<Float>?, ratio: Float) {
        corners = found
        this.ratio = ratio
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = minOf(width.toFloat(), height * ratio)
        val h = w / ratio
        val left = (width - w) / 2
        val top = (height - h) / 2
        cardRatio?.let { drawGuide(canvas, Detect.guide(it, ratio), left, top, w, h) }
        spread?.let { drawBook(canvas, it, RectF(left, top, left + w, top + h)) }
        val c = corners ?: return
        path.reset()
        path.moveTo(left + c[0] * w, top + c[1] * h)
        for (i in 1..3) path.lineTo(left + c[i * 2] * w, top + c[i * 2 + 1] * h)
        path.close()
        canvas.drawPath(path, fill)
        canvas.drawPath(path, line)
    }

    private fun drawGuide(canvas: Canvas, g: List<Float>, left: Float, top: Float, w: Float, h: Float) {
        val box = RectF(left + g[0] * w, top + g[1] * h, left + g[4] * w, top + g[5] * h)
        // Everything around the box is dimmed, so the eye goes to where the card belongs.
        canvas.drawRect(0f, 0f, width.toFloat(), box.top, shade)
        canvas.drawRect(0f, box.bottom, width.toFloat(), height.toFloat(), shade)
        canvas.drawRect(0f, box.top, box.left, box.bottom, shade)
        canvas.drawRect(box.right, box.top, width.toFloat(), box.bottom, shade)
        drawBrackets(canvas, box)
        canvas.drawText(label, box.centerX(), box.top - 12 * density, words)
    }

    private fun drawBrackets(canvas: Canvas, box: RectF) {
        val arm = 28 * density
        for ((x, dx) in listOf(box.left to arm, box.right to -arm)) {
            for ((y, dy) in listOf(box.top to arm, box.bottom to -arm)) {
                canvas.drawLine(x, y, x + dx, y, bracket)
                canvas.drawLine(x, y, x, y + dy, bracket)
            }
        }
    }

    private fun drawBook(canvas: Canvas, two: Boolean, picture: RectF) {
        val box = RectF(picture).apply { inset(16 * density, 16 * density) }
        drawBrackets(canvas, box)
        if (!two) return
        canvas.drawLine(picture.left, picture.centerY(), picture.right, picture.centerY(), fold)
        for ((name, y) in listOf(leftName to (box.top + box.centerY()) / 2, rightName to (box.centerY() + box.bottom) / 2)) {
            val x = box.right - 24 * density
            canvas.save()
            canvas.rotate(90f, x, y)
            canvas.drawText(name, x, y, words)
            canvas.restore()
        }
    }

    private companion object {
        const val TURN_MILLIS = 220L
    }
}
