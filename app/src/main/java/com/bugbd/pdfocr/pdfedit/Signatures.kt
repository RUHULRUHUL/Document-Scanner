package com.bugbd.pdfocr.pdfedit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.io.File

/** Signatures and own stamps, kept as see-through pictures in private storage and left out of backups. */
class Signatures(private val context: Context) {
    enum class Kind(val prefix: String) { SIGNATURE("sign"), STAMP("stamp") }

    private val folder get() = File(context.filesDir, "signatures").apply { mkdirs() }

    fun list(kind: Kind): List<File> = folder.listFiles { file -> file.name.startsWith(kind.prefix) && file.name.endsWith(".png") }
        .orEmpty().sortedByDescending { it.name }

    fun add(kind: Kind, picture: Bitmap): File {
        val file = File(folder, "${kind.prefix}_${System.currentTimeMillis()}.png")
        val partial = File(file.path + ".part")
        try {
            partial.outputStream().use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            check(partial.renameTo(file))
        } finally {
            partial.delete()
        }
        return file
    }

    fun load(file: File): Bitmap? = BitmapFactory.decodeFile(file.path)

    companion object {
        /**
         * Keeps the ink of a photographed signature and drops the paper. Each spot is compared with its
         * surroundings, so a shadow over the paper does not count as ink. Null when there is no ink.
         */
        fun fromPhoto(photo: Bitmap): Bitmap? {
            val scale = minOf(1f, 1000f / maxOf(photo.width, photo.height))
            val w = (photo.width * scale).toInt().coerceAtLeast(1)
            val h = (photo.height * scale).toInt().coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(photo, w, h, true)
            val pixels = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
            fun light(pixel: Int) = (Color.red(pixel) * 3 + Color.green(pixel) * 6 + Color.blue(pixel)) / 10
            val sums = LongArray((w + 1) * (h + 1))
            for (y in 0 until h) {
                var row = 0L
                for (x in 0 until w) {
                    row += light(pixels[y * w + x])
                    sums[(y + 1) * (w + 1) + x + 1] = sums[y * (w + 1) + x + 1] + row
                }
            }
            val reach = maxOf(w, h) / 12 + 1
            for (y in 0 until h) for (x in 0 until w) {
                val left = maxOf(0, x - reach)
                val top = maxOf(0, y - reach)
                val right = minOf(w, x + reach + 1)
                val bottom = minOf(h, y + reach + 1)
                val sum = sums[bottom * (w + 1) + right] - sums[top * (w + 1) + right] -
                    sums[bottom * (w + 1) + left] + sums[top * (w + 1) + left]
                val paper = sum.toFloat() / ((right - left) * (bottom - top))
                val pixel = pixels[y * w + x]
                val ink = ((paper * 0.85f - light(pixel)) / (paper * 0.25f + 1)).coerceIn(0f, 1f)
                pixels[y * w + x] = Color.argb((ink * 255).toInt(), Color.red(pixel) * 2 / 3, Color.green(pixel) * 2 / 3, Color.blue(pixel) * 2 / 3)
            }
            return trimmed(Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888))
        }

        /** Cuts away the empty border. Null when everything is empty. */
        fun trimmed(picture: Bitmap): Bitmap? {
            val w = picture.width
            val h = picture.height
            val pixels = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
            var left = w
            var top = h
            var right = -1
            var bottom = -1
            for (y in 0 until h) for (x in 0 until w) if (Color.alpha(pixels[y * w + x]) > 100) {
                left = minOf(left, x)
                right = maxOf(right, x)
                top = minOf(top, y)
                bottom = maxOf(bottom, y)
            }
            if (right - left < 8 && bottom - top < 8) return null
            return Bitmap.createBitmap(picture, left, top, right - left + 1, bottom - top + 1)
        }

        /** A rubber stamp: bold words in a rounded frame, with a smaller second line such as a date. */
        fun stamp(text: String, below: String, color: Int): Bitmap {
            val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 96f; isFakeBoldText = true; this.color = color }
            val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 44f; this.color = color }
            val width = maxOf(big.measureText(text), small.measureText(below)) + 96
            val tall = big.fontMetrics.run { bottom - top }
            val extra = if (below.isEmpty()) 0f else small.fontMetrics.run { bottom - top }
            val bitmap = Bitmap.createBitmap(width.toInt().coerceIn(1, 4000), (tall + extra + 48).toInt(), Bitmap.Config.ARGB_8888)
            val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 10f; this.color = color }
            Canvas(bitmap).apply {
                drawRoundRect(RectF(8f, 8f, bitmap.width - 8f, bitmap.height - 8f), 28f, 28f, frame)
                drawText(text, (bitmap.width - big.measureText(text)) / 2, 24 - big.fontMetrics.top, big)
                if (below.isNotEmpty()) {
                    drawText(below, (bitmap.width - small.measureText(below)) / 2, 24 + tall - small.fontMetrics.top - 8, small)
                }
            }
            return bitmap
        }
    }
}

/** White paper to sign on with a finger. */
class SignaturePad @JvmOverloads constructor(context: Context, attributes: AttributeSet? = null) : View(context, attributes) {
    private val density = resources.displayMetrics.density
    private val strokes = mutableListOf<Path>()
    private var lastX = 0f
    private var lastY = 0f
    private val rule = Paint().apply { color = 0xFFCBD3D8.toInt(); strokeWidth = density }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.BLACK
    }
    var onChange: () -> Unit = {}
    val isEmpty get() = strokes.isEmpty()

    fun setInk(color: Int) {
        ink.color = color
        invalidate()
    }

    fun clear() {
        strokes.clear()
        onChange()
        invalidate()
    }

    fun picture(): Bitmap? {
        if (width == 0 || isEmpty) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        strokes.forEach { Canvas(bitmap).drawPath(it, ink) }
        return Signatures.trimmed(bitmap)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.WHITE)
        canvas.drawLine(24 * density, height * 0.75f, width - 24 * density, height * 0.75f, rule)
        strokes.forEach { canvas.drawPath(it, ink) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(true)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                strokes.add(Path().apply { moveTo(event.x, event.y); lineTo(event.x + 0.1f, event.y) })
                onChange()
            }
            MotionEvent.ACTION_MOVE -> strokes.lastOrNull()?.let { path ->
                for (i in 0 until event.historySize) path.curve(event.getHistoricalX(i), event.getHistoricalY(i))
                path.curve(event.x, event.y)
                invalidate()
                return true
            }
            else -> return true
        }
        lastX = event.x
        lastY = event.y
        invalidate()
        return true
    }

    private fun Path.curve(x: Float, y: Float) {
        quadTo(lastX, lastY, (lastX + x) / 2, (lastY + y) / 2)
        lastX = x
        lastY = y
    }
}
