package com.bugbd.pdfocr.pdfedit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.ceil

fun Area.rect() = RectF(left, top, right, bottom)

/** Added text. Android draws it, on screen and in the file, so Bangla and Arabic come out right. */
object TextArt {
    @Suppress("DEPRECATION")
    private fun layout(text: String, color: Int, wrap: Float): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = Mark.TEXT_UNITS
            this.color = color
        }
        val natural = ceil(Layout.getDesiredWidth(text, paint)).coerceAtLeast(1f)
        return StaticLayout(text, paint, minOf(natural, wrap.coerceAtLeast(1f)).toInt() + 1, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false)
    }

    /** Text with letters of [size] points whose top left is at x, y, wrapped after [width] points. */
    fun mark(id: Long, page: Int, text: String, color: Int, size: Float, x: Float, y: Float, width: Float): Mark {
        val scale = size / Mark.TEXT_UNITS
        val wrap = width / scale
        val layout = layout(text, color, wrap)
        return Mark(
            id, page, MarkKind.TEXT, Area(x, y, x + layout.width * scale, y + layout.height * scale), color, wrap, text = text
        )
    }

    /** The size of the letters of a text mark, in points. */
    fun size(mark: Mark) = mark.area.width / layout(mark.text, mark.color, mark.size).width * Mark.TEXT_UNITS

    /** What was typed into a form box, made to fit in it. */
    fun inField(page: Int, text: String, area: Area, multiline: Boolean): Mark {
        val size = if (multiline) 11f else minOf(area.height * 0.7f, 12f).coerceAtLeast(4f)
        val mark = mark(0, page, text, Color.BLACK, size, 0f, 0f, if (multiline) area.width - 4 else 10_000f)
        val scale = minOf(1f, (area.width - 4).coerceAtLeast(1f) / mark.area.width, area.height / mark.area.height)
        val height = mark.area.height * scale
        val top = if (multiline) area.top else area.centerY - height / 2
        return mark.copy(area = Area(area.left + 2, top, area.left + 2 + mark.area.width * scale, top + height))
    }

    fun draw(canvas: Canvas, mark: Mark) {
        val layout = layout(mark.text, mark.color, mark.size)
        canvas.save()
        canvas.translate(mark.area.left, mark.area.top)
        canvas.scale(mark.area.width / layout.width, mark.area.height / layout.height)
        layout.draw(canvas)
        canvas.restore()
    }

    /** Sharp enough to print. */
    fun bitmap(mark: Mark): Bitmap {
        val scale = minOf(5f, 3000f / maxOf(mark.area.width, mark.area.height))
        val bitmap = Bitmap.createBitmap(
            ceil(mark.area.width * scale).toInt().coerceAtLeast(1), ceil(mark.area.height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        Canvas(bitmap).apply {
            scale(bitmap.width / mark.area.width, bitmap.height / mark.area.height)
            translate(-mark.area.left, -mark.area.top)
            draw(this, mark)
        }
        return bitmap
    }
}

/** Shows marks on screen. The canvas must be scaled so that one unit is one point of the page. */
class MarkPainter {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val marker = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY) }
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun draw(canvas: Canvas, mark: Mark, pictures: (String) -> Bitmap?) {
        val points = MarkMath.onPage(mark)
        line.color = mark.color
        line.strokeWidth = mark.size
        when (mark.kind) {
            MarkKind.TEXT -> TextArt.draw(canvas, mark)
            MarkKind.PICTURE -> pictures(mark.picture)?.let { canvas.drawBitmap(it, null, mark.area.rect(), picture) }
            MarkKind.REDACT -> canvas.drawRect(mark.area.rect(), fill.apply { color = Color.BLACK })
            MarkKind.HIGHLIGHT -> for (i in points.indices step 4) {
                marker.color = mark.color
                canvas.drawRect(points[i], points[i + 1], points[i + 2], points[i + 3], marker)
            }
            MarkKind.UNDERLINE, MarkKind.STRIKE -> for (i in points.indices step 4) {
                val y = textLine(mark.kind, points[i + 1], points[i + 3])
                line.strokeWidth = textLineWidth(points[i + 1], points[i + 3])
                canvas.drawLine(points[i], y, points[i + 2], y, line)
            }
            MarkKind.RECTANGLE -> canvas.drawRect(mark.area.rect(), line)
            MarkKind.OVAL -> canvas.drawOval(mark.area.rect(), line)
            MarkKind.PEN -> {
                val path = Path().apply { moveTo(points[0], points[1]) }
                for (i in 2 until points.size step 2) path.lineTo(points[i], points[i + 1])
                if (points.size == 2) path.lineTo(points[0] + 0.1f, points[1])
                canvas.drawPath(path, line)
            }
            MarkKind.LINE, MarkKind.ARROW -> {
                canvas.drawLine(points[0], points[1], points[2], points[3], line)
                if (mark.kind == MarkKind.ARROW) {
                    val head = MarkMath.arrowHead(points[0], points[1], points[2], points[3], mark.size)
                    canvas.drawLine(points[2], points[3], head[0], head[1], line)
                    canvas.drawLine(points[2], points[3], head[2], head[3], line)
                }
            }
        }
    }

    companion object {
        /** How far down the line goes that is drawn through or under text. */
        fun textLine(kind: MarkKind, top: Float, bottom: Float) =
            top + (bottom - top) * if (kind == MarkKind.UNDERLINE) 0.92f else 0.55f

        fun textLineWidth(top: Float, bottom: Float) = ((bottom - top) * 0.07f).coerceIn(0.7f, 4f)
    }
}
