package com.bugbd.pdfocr.pdf

/** Margins to cut away, as parts of the page as it is shown (0 = nothing). */
data class Crop(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    val isEmpty get() = left == 0f && top == 0f && right == 0f && bottom == 0f

    /** The same margins measured on a page that is stored unrotated but shown turned by [rotation]. */
    fun unrotated(rotation: Int): Crop = when (Math.floorMod(rotation, 360)) {
        90 -> Crop(left = top, top = right, right = bottom, bottom = left)
        180 -> Crop(left = right, top = bottom, right = left, bottom = top)
        270 -> Crop(left = bottom, top = left, right = top, bottom = right)
        else -> this
    }
}

enum class PaperSize(val width: Float, val height: Float) { A4(595f, 842f), LETTER(612f, 792f), IMAGE(595f, 0f) }

enum class Orientation { AUTO, PORTRAIT, LANDSCAPE }

/** Page size and where the picture goes on it, in points from the bottom left. */
data class Placement(val pageWidth: Float, val pageHeight: Float, val x: Float, val y: Float, val width: Float, val height: Float)

object PdfMath {
    fun place(imageWidth: Int, imageHeight: Int, size: PaperSize, orientation: Orientation, margin: Float): Placement {
        val ratio = imageHeight.toFloat() / imageWidth
        if (size == PaperSize.IMAGE) {
            val width = size.width - 2 * margin
            val height = width * ratio
            return Placement(size.width, height + 2 * margin, margin, margin, width, height)
        }
        val landscape = orientation == Orientation.LANDSCAPE || orientation == Orientation.AUTO && imageWidth > imageHeight
        val pageWidth = if (landscape) size.height else size.width
        val pageHeight = if (landscape) size.width else size.height
        val scale = minOf((pageWidth - 2 * margin) / imageWidth, (pageHeight - 2 * margin) / imageHeight)
        val width = imageWidth * scale
        val height = imageHeight * scale
        return Placement(pageWidth, pageHeight, (pageWidth - width) / 2, (pageHeight - height) / 2, width, height)
    }

    /** Where [query] appears in [text], ignoring case. */
    fun matches(text: String, query: String): List<IntRange> {
        if (query.isBlank()) return emptyList()
        val found = mutableListOf<IntRange>()
        var from = text.indexOf(query, 0, ignoreCase = true)
        while (from >= 0) {
            found += from until from + query.length
            from = text.indexOf(query, from + query.length, ignoreCase = true)
        }
        return found
    }

    /** Page numbers 0 until [count] in groups of [size]. */
    fun groups(count: Int, size: Int): List<IntRange> =
        (0 until count step size.coerceAtLeast(1)).map { it until minOf(it + size.coerceAtLeast(1), count) }
}
