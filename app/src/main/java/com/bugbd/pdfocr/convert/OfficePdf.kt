package com.bugbd.pdfocr.convert

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.Layout.Alignment
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import java.io.File
import java.io.IOException

/**
 * A simple PDF from a Word, Excel or PowerPoint file: the text and tables, not the exact look.
 * Android lays out the text, so every script it can show comes out right and stays selectable.
 */
object OfficePdf {
    private const val MARGIN = 40f
    private const val MAX_PAGES = 500

    private class Writer(private val width: Int, private val height: Int) {
        val document = PdfDocument()
        private var page: PdfDocument.Page? = null
        private var number = 0
        var y = MARGIN
        val space get() = width - 2 * MARGIN
        private val bottom get() = height - MARGIN
        private val line = Paint().apply { style = Paint.Style.STROKE; color = Color.LTGRAY }

        fun newPage() {
            page?.let { document.finishPage(it) }
            if (++number > MAX_PAGES) throw IOException("Too many pages")
            page = document.startPage(PdfDocument.PageInfo.Builder(width, height, number).create())
            y = MARGIN
        }

        private fun canvas(): Canvas {
            if (page == null) newPage()
            return page!!.canvas
        }

        private fun layout(text: CharSequence, paint: TextPaint, width: Float) = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .build()

        /** A paragraph that may run over several pages, broken between lines. */
        fun text(text: String, paint: TextPaint, after: Float = 6f) {
            canvas()
            val layout = layout(text, paint, space)
            var first = 0
            while (first < layout.lineCount) {
                val top = layout.getLineTop(first)
                var last = first
                while (last < layout.lineCount && y + layout.getLineBottom(last) - top <= bottom) last++
                if (last == first) {
                    if (y > MARGIN) {
                        newPage()
                        continue
                    }
                    last = first + 1
                }
                val canvas = canvas()
                canvas.save()
                canvas.translate(MARGIN, y - top)
                canvas.clipRect(0, top, space.toInt(), layout.getLineBottom(last - 1))
                layout.draw(canvas)
                canvas.restore()
                y += layout.getLineBottom(last - 1) - top
                first = last
                if (first < layout.lineCount) newPage()
            }
            y += after
        }

        fun table(rows: List<List<String>>, paint: TextPaint) {
            val columns = rows.maxOfOrNull { it.size } ?: return
            if (columns == 0) return
            // Wider columns for longer contents, within limits.
            val weights = (0 until columns).map { c -> rows.maxOf { it.getOrElse(c) { "" }.length }.coerceIn(4, 30).toFloat() }
            val widths = weights.map { space * it / weights.sum() }
            val padding = 3f
            canvas()
            for (row in rows) {
                val cells = widths.mapIndexed { c, w -> layout(row.getOrElse(c) { "" }, paint, w - 2 * padding) }
                val tall = minOf(cells.maxOf { it.height } + 2 * padding, bottom - MARGIN)
                if (y + tall > bottom) newPage()
                val canvas = canvas()
                var x = MARGIN
                cells.forEachIndexed { c, cell ->
                    canvas.drawRect(x, y, x + widths[c], y + tall, line)
                    canvas.save()
                    canvas.clipRect(x, y, x + widths[c], y + tall)
                    canvas.translate(x + padding, y + padding)
                    cell.draw(canvas)
                    canvas.restore()
                    x += widths[c]
                }
                y += tall
            }
            y += 10f
        }

        fun save(out: File) {
            canvas()
            page?.let { document.finishPage(it) }
            page = null
            out.outputStream().use { document.writeTo(it) }
        }
    }

    private fun paint(size: Float, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        color = Color.BLACK
        isFakeBoldText = bold
    }

    private fun write(writer: Writer, out: File, content: Writer.() -> Unit) {
        try {
            writer.content()
            writer.save(out)
        } finally {
            writer.document.close()
        }
    }

    fun convert(source: File, extension: String, out: File) {
        when (extension.lowercase()) {
            "docx" -> {
                val blocks = Ooxml.readDocx(source)
                write(Writer(595, 842), out) {
                    for (block in blocks) when (block) {
                        is Block.Text -> text(block.text, paint(if (block.heading) 16f else 11f, block.heading))
                        is Block.Table -> table(block.rows, paint(10f))
                        Block.PageBreak -> newPage()
                    }
                }
            }

            "xlsx" -> {
                val sheets = Ooxml.readXlsx(source).filter { sheet -> sheet.rows.any { row -> row.any { it.isNotEmpty() } } }
                val wide = sheets.any { sheet -> sheet.rows.any { it.size > 6 } }
                write(if (wide) Writer(842, 595) else Writer(595, 842), out) {
                    sheets.forEachIndexed { i, sheet ->
                        if (i > 0) newPage()
                        text(sheet.name, paint(14f, true))
                        table(sheet.rows, paint(9f))
                    }
                }
            }

            "pptx" -> {
                val slides = Ooxml.readPptx(source)
                write(Writer(842, 474), out) {
                    slides.forEachIndexed { i, paragraphs ->
                        if (i > 0) newPage()
                        paragraphs.forEachIndexed { n, words -> text(words, paint(if (n == 0) 22f else 14f, n == 0), 10f) }
                    }
                }
            }

            else -> throw IOException("Unsupported file")
        }
    }
}
