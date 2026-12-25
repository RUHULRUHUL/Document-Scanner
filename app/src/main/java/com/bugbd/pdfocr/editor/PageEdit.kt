package com.bugbd.pdfocr.editor

import com.bugbd.pdfocr.R

enum class Filter(val label: Int) {
    ORIGINAL(R.string.filter_original),
    AUTO(R.string.filter_auto),
    MAGIC(R.string.filter_magic),
    BW(R.string.filter_bw),
    GRAY(R.string.filter_gray),
    LIGHTEN(R.string.filter_lighten),
    DARKEN(R.string.filter_darken),
    CONTRAST(R.string.filter_contrast),
    CLARITY(R.string.filter_clarity),
    CLEAN(R.string.filter_clean),
    NO_INK(R.string.filter_no_ink),
    WHITEBOARD(R.string.filter_whiteboard),
    SCREEN(R.string.filter_screen),
    RESTORE(R.string.filter_restore),
}

/** The whole page: corners top-left, top-right, bottom-right, bottom-left as fractions of the original. */
val FULL_PAGE = listOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)

/**
 * One page: the untouched original image and the changes to apply to it. Nothing is ever written
 * back into the original, so every change can be undone.
 */
data class PageEdit(
    val file: String,
    val crop: List<Float> = FULL_PAGE,
    val rotation: Int = 0,
    val filter: Filter = Filter.ORIGINAL,
    val strength: Int = 100,
    val brightness: Int = 0,
    val contrast: Int = 0,
    val sharpness: Int = 0,
    val noise: Int = 0,
    /** Marks rubbed out: x, y, radius triples as fractions of the original. */
    val erase: List<Float> = emptyList(),
) {
    fun rotated() = copy(rotation = (rotation + 90) % 360)

    fun encode() = listOf(
        file, crop.joinToString(","), rotation, filter.name, strength, brightness, contrast, sharpness, noise, erase.joinToString(",")
    ).joinToString("|")

    companion object {
        fun decode(line: String): PageEdit? = runCatching {
            val f = line.split('|')
            PageEdit(
                f[0], f[1].split(',').map { it.toFloat() }.also { require(it.size == 8) }, f[2].toInt(),
                Filter.valueOf(f[3]), f[4].toInt(), f[5].toInt(), f[6].toInt(), f[7].toInt(), f[8].toInt(),
                f.getOrNull(9).orEmpty().split(',').filter { it.isNotEmpty() }.map { it.toFloat() }
            )
        }.getOrNull()
    }
}

/** Where a point of the original appears after the page is rotated clockwise (all as fractions). */
fun rotatePoint(x: Float, y: Float, rotation: Int): Pair<Float, Float> = when (((rotation % 360) + 360) % 360) {
    90 -> (1 - y) to x
    180 -> (1 - x) to (1 - y)
    270 -> y to (1 - x)
    else -> x to y
}

/** True when the four corners still form a shape a page can be straightened from. */
fun isConvex(corners: List<Float>): Boolean {
    var sign = 0
    for (i in 0 until 4) {
        fun x(k: Int) = corners[(k % 4) * 2]
        fun y(k: Int) = corners[(k % 4) * 2 + 1]
        val cross = (x(i + 1) - x(i)) * (y(i + 2) - y(i + 1)) - (y(i + 1) - y(i)) * (x(i + 2) - x(i + 1))
        val turn = if (cross > 0.0005f) 1 else if (cross < -0.0005f) -1 else return false
        if (sign != 0 && turn != sign) return false
        sign = turn
    }
    return true
}
