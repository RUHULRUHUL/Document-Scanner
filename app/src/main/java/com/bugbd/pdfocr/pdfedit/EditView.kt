package com.bugbd.pdfocr.pdfedit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import androidx.core.graphics.ColorUtils
import com.bugbd.pdfocr.convert.Box
import com.google.android.material.color.MaterialColors
import kotlin.math.hypot

/** One page that can be drawn on. Two fingers always zoom and move the page; one finger uses the tool. */
class EditView @JvmOverloads constructor(context: Context, attributes: AttributeSet? = null) : View(context, attributes) {
    interface Listener {
        fun onDrawn(kind: MarkKind, area: Area, points: List<Float>)
        fun onSelected(id: Long?)
        fun onChanged(mark: Mark)
        fun onTapped(x: Float, y: Float)
        fun onField(field: FormField)
    }

    /** What a finger does: draw this kind of mark, or with null move things (or tap, see [taps]). */
    var draws: MarkKind? = null
    var taps = false
    var showFields = false
    var color = Color.BLACK
    var lineSize = 2f
    var listener: Listener? = null
    var words: List<Box> = emptyList()
    var pictures: (String) -> Bitmap? = { null }

    private var page: Bitmap? = null
    private var size = PageSize(1f, 1f)
    private var marks: List<Mark> = emptyList()
    private var fields: List<FormField> = emptyList()
    private var values: Map<String, String> = emptyMap()
    private var selected: Long? = null

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val painter = MarkPainter()
    private val paper = Paint(Paint.FILTER_BITMAP_FLAG)
    private val accent = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)

    /** The app color for lines on the page. Paper is white in both themes, so a pale one gives way to its deep shade. */
    private val active =
        if (ColorUtils.calculateContrast(accent, Color.WHITE) >= 4.5) accent
        else MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimaryContainer)
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = active
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    // The page on screen: a point p is shown at offset + p * scale.
    private var zoom = 1f
    private var offsetX = 0f
    private var offsetY = 0f
    private val fit get() = minOf((width - 24 * density) / size.width, (height - 24 * density) / size.height).coerceAtLeast(0.01f)
    private val scale get() = fit * zoom

    private enum class Drag { NONE, DRAW, MOVE, RESIZE, PAN, PINCH }

    private var drag = Drag.NONE
    private var corner = Corner.BOTTOM_RIGHT
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var travelled = false
    private val drawn = mutableListOf<Float>()

    /** The mark being drawn, moved or resized; it is only reported when the finger lifts. */
    private var live: Mark? = null

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val before = scale
            zoom = (zoom * detector.scaleFactor).coerceIn(1f, 6f)
            val change = scale / before
            offsetX = detector.focusX - (detector.focusX - offsetX) * change
            offsetY = detector.focusY - (detector.focusY - offsetY) * change
            settle()
            return true
        }
    })

    fun show(bitmap: Bitmap?, pageSize: PageSize) {
        page = bitmap
        size = pageSize
        zoom = 1f
        settle()
    }

    fun update(marks: List<Mark>, fields: List<FormField>, values: Map<String, String>, selected: Long?) {
        this.marks = marks
        this.fields = fields
        this.values = values
        this.selected = selected
        invalidate()
    }

    /** The middle of the part of the page that can be seen now. */
    fun middle(): Pair<Float, Float> =
        ((width / 2f - offsetX) / scale).coerceIn(0f, size.width) to ((height / 2f - offsetY) / scale).coerceIn(0f, size.height)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = settle()

    /**
     * Centres the page sideways and puts it at the top, so it does not jump when the panels below come
     * and go. A page larger than the screen keeps its edges at the screen's.
     */
    private fun settle() {
        val margin = 12 * density
        fun place(offset: Float, content: Float, room: Int, small: Float): Float {
            return if (content + 2 * margin <= room + 1) small else offset.coerceIn(minOf(room - content - margin, margin), margin)
        }
        offsetX = place(offsetX, size.width * scale, width, (width - size.width * scale) / 2)
        offsetY = place(offsetY, size.height * scale, height, margin)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val bitmap = page ?: return
        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        canvas.clipRect(0f, 0f, size.width, size.height)
        canvas.drawBitmap(bitmap, null, Area(0f, 0f, size.width, size.height).rect(), paper)
        fields.forEach { drawField(canvas, it) }
        val moving = live
        for (mark in marks) painter.draw(canvas, if (mark.id == moving?.id) moving else mark, pictures)
        if (moving != null && marks.none { it.id == moving.id }) painter.draw(canvas, moving, pictures)
        canvas.restore()

        val chosen = moving?.takeIf { it.id == selected } ?: marks.firstOrNull { it.id == selected } ?: return
        val area = handles(chosen.area)
        canvas.drawRect(area.rect(), frame)
        for ((x, y) in corners(area).values) {
            dot.color = Color.WHITE
            canvas.drawCircle(x, y, 8 * density, dot)
            dot.color = active
            canvas.drawCircle(x, y, 6 * density, dot)
        }
    }

    private fun drawField(canvas: Canvas, field: FormField) {
        val value = values[field.name]
        val area = field.area
        if (value != null) {
            // The picture of the page still shows the old value.
            dot.color = Color.WHITE
            canvas.drawRect(area.rect(), dot)
        }
        if (showFields) {
            dot.color = accent
            dot.alpha = 45
            canvas.drawRect(area.rect(), dot)
            dot.alpha = 255
        }
        if (value.isNullOrEmpty()) return
        if (field.kind != FieldKind.TICK) painter.draw(canvas, TextArt.inField(field.page, value, area, field.multiline), pictures)
        else if (value == field.on) {
            val side = minOf(area.width, area.height)
            val tick = Paint(frame).apply { strokeWidth = side * 0.14f; color = Color.BLACK }
            val x = area.centerX - side / 2
            val y = area.centerY - side / 2
            canvas.drawLine(x + side * 0.2f, y + side * 0.52f, x + side * 0.42f, y + side * 0.75f, tick)
            canvas.drawLine(x + side * 0.42f, y + side * 0.75f, x + side * 0.8f, y + side * 0.25f, tick)
        }
    }

    private fun onScreen(area: Area) = Area(
        offsetX + area.left * scale, offsetY + area.top * scale, offsetX + area.right * scale, offsetY + area.bottom * scale
    )

    /** The frame stands a little outside, so its corners do not hide small text. */
    private fun handles(area: Area) = onScreen(area).grown(10 * density)

    private fun corners(area: Area) = mapOf(
        Corner.TOP_LEFT to (area.left to area.top), Corner.TOP_RIGHT to (area.right to area.top),
        Corner.BOTTOM_LEFT to (area.left to area.bottom), Corner.BOTTOM_RIGHT to (area.right to area.bottom)
    )

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (page == null) return false
        pinch.onTouchEvent(event)
        val x = (event.x - offsetX) / scale
        val y = (event.y - offsetY) / scale
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                startX = event.x
                startY = event.y
                travelled = false
                begin(event.x, event.y, x, y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                live = null
                drag = Drag.PINCH
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!travelled && hypot(event.x - startX, event.y - startY) > slop) travelled = true
                follow(event, x, y)
            }
            MotionEvent.ACTION_UP -> finish(x, y)
            MotionEvent.ACTION_CANCEL -> {
                live = null
                drag = Drag.NONE
                invalidate()
            }
        }
        if (event.pointerCount > 1) {
            lastX = (event.getX(0) + event.getX(1)) / 2
            lastY = (event.getY(0) + event.getY(1)) / 2
        } else {
            lastX = event.x
            lastY = event.y
        }
        return true
    }

    private fun begin(screenX: Float, screenY: Float, x: Float, y: Float) {
        val kind = draws
        if (kind != null) {
            drag = Drag.DRAW
            drawn.clear()
            drawn += listOf(inPageX(x), inPageY(y))
            return
        }
        drag = Drag.PAN
        if (taps) return
        val current = marks.firstOrNull { it.id == selected }
        if (current != null) {
            val near = corners(handles(current.area)).minByOrNull { (_, at) -> hypot(at.first - screenX, at.second - screenY) }!!
            if (hypot(near.value.first - screenX, near.value.second - screenY) < 24 * density) {
                corner = near.key
                drag = Drag.RESIZE
                return
            }
        }
        val reach = 10 * density / scale
        val touched = current?.takeIf { it.area.grown(reach).contains(x, y) }
            ?: marks.lastOrNull { it.area.grown(reach).contains(x, y) } ?: return
        if (touched.id != selected) listener?.onSelected(touched.id)
        drag = Drag.MOVE
    }

    private fun inPageX(x: Float) = x.coerceIn(0f, size.width)
    private fun inPageY(y: Float) = y.coerceIn(0f, size.height)

    private fun follow(event: MotionEvent, x: Float, y: Float) {
        val current = marks.firstOrNull { it.id == selected }
        when (drag) {
            Drag.PINCH -> if (event.pointerCount > 1) {
                offsetX += (event.getX(0) + event.getX(1)) / 2 - lastX
                offsetY += (event.getY(0) + event.getY(1)) / 2 - lastY
                settle()
            }
            Drag.PAN -> if (travelled) {
                offsetX += event.x - lastX
                offsetY += event.y - lastY
                settle()
            }
            Drag.MOVE -> if (travelled && current != null) {
                live = MarkMath.move(current, (event.x - startX) / scale, (event.y - startY) / scale, size)
            }
            Drag.RESIZE -> if (travelled && current != null) {
                val (cornerX, cornerY) = corners(current.area).getValue(corner)
                live = MarkMath.resize(
                    current, corner, inPageX(cornerX + (event.x - startX) / scale), inPageY(cornerY + (event.y - startY) / scale)
                )
            }
            Drag.DRAW -> {
                if (draws == MarkKind.PEN) {
                    for (i in 0 until event.historySize) {
                        addPoint((event.getHistoricalX(i) - offsetX) / scale, (event.getHistoricalY(i) - offsetY) / scale)
                    }
                    addPoint(x, y)
                } else {
                    while (drawn.size > 2) drawn.removeAt(drawn.lastIndex)
                    drawn += listOf(inPageX(x), inPageY(y))
                }
                live = draft()
            }
            Drag.NONE -> Unit
        }
        invalidate()
    }

    private fun addPoint(x: Float, y: Float) {
        val px = inPageX(x)
        val py = inPageY(y)
        // Closer points than this cannot be told apart and only make the file larger.
        if (hypot(px - drawn[drawn.size - 2], py - drawn[drawn.size - 1]) * scale > 2 * density) drawn += listOf(px, py)
    }

    private fun draft(): Mark? {
        val kind = draws ?: return null
        if (kind == MarkKind.PEN) {
            val (area, points) = MarkMath.fromPoints(drawn)
            return Mark(DRAFT, 0, kind, area, color, lineSize, points)
        }
        if (drawn.size < 4) return null
        val (x1, y1, x2, y2) = drawn
        if (kind == MarkKind.LINE || kind == MarkKind.ARROW) {
            val (area, points) = MarkMath.fromPoints(drawn)
            return Mark(DRAFT, 0, kind, area, color, lineSize, points)
        }
        val box = Area.between(x1, y1, x2, y2)
        if (!kind.followsText) return Mark(DRAFT, 0, kind, box, color, lineSize)
        // Scans have no words to follow, so there the dragged box itself is marked.
        val lines = if (words.isEmpty()) listOf(box) else MarkMath.textBetween(words, x1, y1, x2, y2)
        if (lines.isEmpty()) return null
        val (area, points) = MarkMath.fromLines(lines)
        return Mark(DRAFT, 0, kind, area, color, lineSize, points)
    }

    private fun finish(x: Float, y: Float) {
        val done = live
        val was = drag
        live = null
        drag = Drag.NONE
        when (was) {
            Drag.DRAW -> {
                val mark = done ?: draft()
                val large = mark != null && (mark.area.width * scale > slop || mark.area.height * scale > slop)
                // A dot is a fine thing to draw with a pen; for the rest it is a slip of the finger.
                if (mark != null && (mark.kind == MarkKind.PEN || large && travelled)) {
                    listener?.onDrawn(mark.kind, mark.area, mark.points)
                }
            }
            Drag.MOVE, Drag.RESIZE -> if (done != null) listener?.onChanged(done)
            Drag.PAN -> if (!travelled) {
                val field = if (showFields) fields.firstOrNull { it.area.grown(6 * density / scale).contains(x, y) } else null
                when {
                    field != null -> listener?.onField(field)
                    taps -> if (x in 0f..size.width && y in 0f..size.height) listener?.onTapped(x, y)
                    selected != null -> listener?.onSelected(null)
                }
            }
            else -> Unit
        }
        invalidate()
    }

    private companion object {
        const val DRAFT = -1L
    }
}
