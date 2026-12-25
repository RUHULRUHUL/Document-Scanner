package com.bugbd.pdfocr.pdfedit

import com.bugbd.pdfocr.convert.Box
import com.bugbd.pdfocr.convert.Layout

/** A rectangle in points on the page as it is shown; y grows downwards from the top left. */
data class Area(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2

    fun moved(dx: Float, dy: Float) = Area(left + dx, top + dy, right + dx, bottom + dy)
    fun grown(by: Float) = Area(left - by, top - by, right + by, bottom + by)
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
    fun touches(other: Area) = left < other.right && other.left < right && top < other.bottom && other.top < bottom
    fun joined(other: Area) =
        Area(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

    companion object {
        fun between(x1: Float, y1: Float, x2: Float, y2: Float) =
            Area(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
    }
}

data class PageSize(val width: Float, val height: Float)

enum class MarkKind {
    TEXT, HIGHLIGHT, UNDERLINE, STRIKE, PEN, RECTANGLE, OVAL, LINE, ARROW, PICTURE, REDACT;

    /** These would look wrong when stretched in one direction only. */
    val keepsShape get() = this == TEXT || this == PICTURE
    val followsText get() = this == HIGHLIGHT || this == UNDERLINE || this == STRIKE
}

/**
 * One thing added to a page. [points] are parts of [area], so moving or resizing only changes [area]:
 * x, y pairs for pens and lines; left, top, right, bottom for each line of marked text.
 * [size] is the line width in points; for text, the width it wraps at in [TEXT_UNITS] letters' units.
 */
data class Mark(
    val id: Long,
    val page: Int,
    val kind: MarkKind,
    val area: Area,
    val color: Int,
    val size: Float = 2f,
    val points: List<Float> = emptyList(),
    val text: String = "",
    val picture: String = ""
) {
    companion object {
        /** Letter height that text is laid out at before it is scaled into its area. */
        const val TEXT_UNITS = 64f
    }
}

data class EditState(val marks: List<Mark> = emptyList(), val fields: Map<String, String> = emptyMap())

/** Every state so far, so each step can be taken back and repeated. */
class History {
    private val states = mutableListOf(EditState())
    private var at = 0

    val now get() = states[at]
    val canUndo get() = at > 0
    val canRedo get() = at < states.lastIndex

    fun push(state: EditState) {
        if (state == now) return
        while (states.size > at + 1) states.removeAt(states.lastIndex)
        states.add(state)
        if (states.size > LIMIT) states.removeAt(0)
        at = states.lastIndex
    }

    fun undo() { if (canUndo) at-- }
    fun redo() { if (canRedo) at++ }

    private companion object { const val LIMIT = 200 }
}

enum class Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

object MarkMath {
    /** Turns drawn points into an area and parts of it. */
    fun fromPoints(points: List<Float>): Pair<Area, List<Float>> {
        val xs = points.filterIndexed { i, _ -> i % 2 == 0 }
        val ys = points.filterIndexed { i, _ -> i % 2 == 1 }
        val area = Area(xs.min(), ys.min(), xs.max(), ys.max())
        return area to parts(points, area)
    }

    fun fromLines(lines: List<Area>): Pair<Area, List<Float>> {
        val area = lines.reduce { a, b -> a.joined(b) }
        return area to parts(lines.flatMap { listOf(it.left, it.top, it.right, it.bottom) }, area)
    }

    private fun parts(points: List<Float>, area: Area) = points.mapIndexed { i, value ->
        if (i % 2 == 0) { if (area.width > 0) (value - area.left) / area.width else 0f }
        else if (area.height > 0) (value - area.top) / area.height else 0f
    }

    /** The points of a mark, back on the page. */
    fun onPage(mark: Mark): List<Float> = mark.points.mapIndexed { i, part ->
        if (i % 2 == 0) mark.area.left + part * mark.area.width else mark.area.top + part * mark.area.height
    }

    /** Moves [mark], keeping its middle on the page so it can always be reached again. */
    fun move(mark: Mark, dx: Float, dy: Float, page: PageSize): Mark {
        val x = (mark.area.centerX + dx).coerceIn(0f, page.width) - mark.area.centerX
        val y = (mark.area.centerY + dy).coerceIn(0f, page.height) - mark.area.centerY
        return mark.copy(area = mark.area.moved(x, y))
    }

    /** Drags one corner to x, y while the opposite one stays. */
    fun resize(mark: Mark, corner: Corner, x: Float, y: Float): Mark {
        val a = mark.area
        val fromLeft = corner == Corner.TOP_LEFT || corner == Corner.BOTTOM_LEFT
        val fromTop = corner == Corner.TOP_LEFT || corner == Corner.TOP_RIGHT
        var width = (if (fromLeft) a.right - x else x - a.left).coerceAtLeast(SMALLEST)
        var height = (if (fromTop) a.bottom - y else y - a.top).coerceAtLeast(SMALLEST)
        if (mark.kind.keepsShape && a.width > 0 && a.height > 0) {
            val scale = maxOf(width / a.width, height / a.height, SMALLEST / minOf(a.width, a.height))
            width = a.width * scale
            height = a.height * scale
        }
        return mark.copy(
            area = Area(
                if (fromLeft) a.right - width else a.left, if (fromTop) a.bottom - height else a.top,
                if (fromLeft) a.right else a.left + width, if (fromTop) a.bottom else a.top + height
            )
        )
    }

    /** The same place on a page of another size, such as a signature repeated on several pages. */
    fun onto(mark: Mark, from: PageSize, to: PageSize, page: Int, id: Long): Mark {
        val scale = minOf(to.width / from.width, to.height / from.height)
        val width = mark.area.width * scale
        val height = mark.area.height * scale
        val x = mark.area.centerX / from.width * to.width - width / 2
        val y = mark.area.centerY / from.height * to.height - height / 2
        return mark.copy(id = id, page = page, area = Area(x, y, x + width, y + height))
    }

    /** The lines of text from the word nearest one point to the word nearest the other. */
    fun textBetween(words: List<Box>, x1: Float, y1: Float, x2: Float, y2: Float): List<Area> {
        val lines = Layout.lines(words)
        val order = lines.flatten()
        fun nearest(x: Float, y: Float) = order.indices.minByOrNull { i ->
            val word = order[i]
            val dx = maxOf(word.left - x, x - word.right, 0f)
            val dy = maxOf(word.top - y, y - word.bottom, 0f)
            // Being on the right line matters more than being close sideways.
            dx * dx + dy * dy * 9
        }
        val a = nearest(x1, y1) ?: return emptyList()
        val b = nearest(x2, y2) ?: return emptyList()
        val chosen = minOf(a, b)..maxOf(a, b)
        var index = 0
        return lines.mapNotNull { line ->
            line.filter { index++ in chosen }.map { it.area() }.reduceOrNull { p, q -> p.joined(q) }
        }
    }

    /** The two barbs of an arrow that ends at x2, y2. */
    fun arrowHead(x1: Float, y1: Float, x2: Float, y2: Float, width: Float): List<Float> {
        val angle = kotlin.math.atan2(y2 - y1, x2 - x1)
        val length = 8f + width * 3
        fun barb(turn: Double) = listOf(
            x2 - length * kotlin.math.cos(angle + turn).toFloat(), y2 - length * kotlin.math.sin(angle + turn).toFloat()
        )
        return barb(0.5) + barb(-0.5)
    }

    private const val SMALLEST = 8f
}

fun Box.area() = Area(left, top, right, bottom)

/** Something on a page that looks private. */
data class PrivateHit(val page: Int, val text: String, val areas: List<Area>)

/** Finds emails and phone numbers. Only suggestions: the user decides what is hidden. */
object PrivateInfo {
    private val EMAIL = Regex("[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}-]+(\\.[\\p{L}\\p{N}-]+)+")
    private val PHONE = Regex("(?<![\\p{L}\\p{Nd}])[+(]?\\p{Nd}(?:[ ().-]{0,3}\\p{Nd}){8,14}(?![\\p{L}\\p{Nd}])")

    fun find(page: Int, words: List<Box>): List<PrivateHit> = Layout.lines(words).flatMap { line ->
        val text = StringBuilder()
        val owner = mutableListOf<Int>()
        line.forEachIndexed { i, word ->
            if (i > 0) { text.append(' '); owner.add(-1) }
            text.append(word.text)
            repeat(word.text.length) { owner.add(i) }
        }
        (EMAIL.findAll(text) + PHONE.findAll(text)).map { match ->
            // Whole words are covered: too much is safer than too little.
            val hit = match.range.map { owner[it] }.filter { it >= 0 }.distinct().map { line[it].area() }
            PrivateHit(page, match.value, listOf(hit.reduce { a, b -> a.joined(b) }))
        }.toList()
    }
}
