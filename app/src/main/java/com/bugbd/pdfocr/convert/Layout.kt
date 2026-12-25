package com.bugbd.pdfocr.convert

/** A word and where it is on its page. Any unit will do, as long as y grows downwards. */
data class Box(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val height get() = bottom - top
    val middle get() = (top + bottom) / 2
}

/** Turns words with positions back into lines, paragraphs and simple tables. */
object Layout {
    private val RTL = Regex("[\\u0590-\\u08FF\\uFB1D-\\uFDFF\\uFE70-\\uFEFF]")

    private fun typicalHeight(words: List<Box>) = words.map { it.height }.sorted()[words.size / 2].coerceAtLeast(1f)

    /** Words on one line, top to bottom, each line in reading order. */
    fun lines(words: List<Box>): List<List<Box>> {
        if (words.isEmpty()) return emptyList()
        val rows = mutableListOf<MutableList<Box>>()
        for (word in words.sortedBy { it.middle }) {
            val row = rows.lastOrNull()
            val middle = row?.map { it.middle }?.average()?.toFloat()
            if (row != null && middle != null && word.middle - middle < typicalHeight(words) * 0.6f) row.add(word)
            else rows.add(mutableListOf(word))
        }
        return rows.map { row ->
            if (row.any { RTL.containsMatchIn(it.text) }) row.sortedByDescending { it.left } else row.sortedBy { it.left }
        }
    }

    /** Lines that follow each other closely are one paragraph. */
    fun paragraphs(words: List<Box>): List<String> {
        val lines = lines(words)
        if (lines.isEmpty()) return emptyList()
        val height = typicalHeight(words)
        val result = mutableListOf(StringBuilder())
        var bottom = lines.first().maxOf { it.bottom }
        lines.forEachIndexed { index, line ->
            if (index > 0 && line.minOf { it.top } - bottom > height * 0.8f) result.add(StringBuilder())
            val text = result.last()
            if (text.isNotEmpty()) text.append(' ')
            text.append(line.joinToString(" ") { it.text })
            bottom = line.maxOf { it.bottom }
        }
        return result.map { it.toString() }
    }

    /** Rows and columns: words far apart are different cells, and cells that line up share a column. */
    fun table(words: List<Box>): List<List<String>> {
        if (words.isEmpty()) return emptyList()
        val height = typicalHeight(words)
        val rows = lines(words).map { line ->
            val cells = mutableListOf<MutableList<Box>>()
            for (word in line.sortedBy { it.left }) {
                val cell = cells.lastOrNull()
                if (cell != null && word.left - cell.maxOf { it.right } < height * 1.2f) cell.add(word)
                else cells.add(mutableListOf(word))
            }
            cells.map { cell ->
                Box(cell.joinToString(" ") { it.text }, cell.minOf { it.left }, 0f, cell.maxOf { it.right }, 0f)
            }
        }
        // Columns are the stretches of the page that some cell covers. A line with one wide cell, such as
        // a heading, would glue every column together, so it does not take part.
        val spans = rows.filter { it.size > 1 }.flatten().ifEmpty { rows.flatten() }.sortedBy { it.left }
        val columns = mutableListOf<ClosedFloatingPointRange<Float>>()
        for (cell in spans) {
            val last = columns.lastOrNull()
            if (last != null && cell.left <= last.endInclusive) {
                columns[columns.lastIndex] = last.start..maxOf(last.endInclusive, cell.right)
            } else columns.add(cell.left..cell.right)
        }
        return rows.map { row ->
            val out = Array(columns.size) { "" }
            for (cell in row) {
                var column = columns.indexOfLast { it.start <= cell.left + height / 2 }.coerceAtLeast(0)
                while (out[column].isNotEmpty() && column < out.lastIndex) column++
                out[column] = if (out[column].isEmpty()) cell.text else "${out[column]} ${cell.text}"
            }
            out.toList()
        }
    }
}
