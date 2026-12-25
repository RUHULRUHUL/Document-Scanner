package com.bugbd.pdfocr.ocr

/** One recognized text line, in pixel coordinates of the processed page. [block] groups a paragraph. */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val confidence: Float,
    val block: Int
) {
    val width get() = right - left
    val height get() = bottom - top
}

object OcrLayout {

    /**
     * Combines the output of several recognizers run over the same page. Where two lines cover the
     * same area, the one with more non-Latin letters wins (only a model for that script can produce
     * them), then the higher confidence.
     */
    fun merge(results: List<List<OcrLine>>): List<OcrLine> {
        if (results.size <= 1) return results.firstOrNull().orEmpty()
        // Block ids are only unique per recognizer.
        val all = results.flatMapIndexed { index, lines -> lines.map { it.copy(block = it.block * results.size + index) } }
        val ranked = all.sortedWith(
            compareByDescending<OcrLine> { nonLatinLetters(it.text) }.thenByDescending { it.confidence }
        )
        val kept = mutableListOf<OcrLine>()
        for (line in ranked) if (kept.none { overlaps(it, line) }) kept += line
        return kept
    }

    /** Plain text in reading order: one row per line, a blank row between paragraphs. */
    fun toText(lines: List<OcrLine>): String =
        orderedBlocks(lines).joinToString("\n\n") { block ->
            block.joinToString("\n") { it.text.trim() }
        }.trim()

    /** All lines in reading order. */
    fun ordered(lines: List<OcrLine>): List<OcrLine> = orderedBlocks(lines).flatten()

    private fun orderedBlocks(lines: List<OcrLine>): List<List<OcrLine>> {
        val blocks = lines.filter { it.text.isNotBlank() }
            .groupBy { it.block }.values
            .map { block -> block.sortedWith(compareBy({ it.top }, { it.left })) }
            .sortedBy { it.first().top }

        // Blocks that start on the same line (columns, label/value pairs) read left to right.
        val rows = mutableListOf<MutableList<List<OcrLine>>>()
        for (block in blocks) {
            val first = rows.lastOrNull()?.first()?.first()
            if (first != null && block.first().top < first.top + first.height / 2) {
                rows.last().add(block)
            } else {
                rows.add(mutableListOf(block))
            }
        }
        return rows.flatMap { row -> row.sortedBy { block -> block.minOf { it.left } } }
    }

    private fun overlaps(a: OcrLine, b: OcrLine): Boolean {
        val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        if (w <= 0 || h <= 0) return false
        val smaller = minOf(a.width.toLong() * a.height, b.width.toLong() * b.height)
        return w.toLong() * h * 2 > smaller
    }

    private fun nonLatinLetters(text: String): Int = text.count { it.isLetter() && it.code > 0x24F }
}
