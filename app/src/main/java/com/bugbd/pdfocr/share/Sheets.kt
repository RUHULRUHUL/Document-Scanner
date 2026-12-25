package com.bugbd.pdfocr.share

import android.graphics.Bitmap
import com.bugbd.pdfocr.pdf.PageRender
import com.bugbd.pdfocr.pdf.PdfEngine
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.File
import java.io.IOException

/** Several pages on one sheet of paper, as they look on screen. */
object Sheets {
    val CHOICES = listOf(1, 2, 4, 6, 9)
    private const val EDGE = 18f
    private const val GAP = 10f
    private const val PIXELS_PER_POINT = 300f / 72f

    data class Cell(val left: Float, val top: Float, val width: Float, val height: Float)

    fun count(pages: Int, perSheet: Int) = (pages + perSheet - 1) / perSheet

    /** Rows and columns that leave pages of this shape (width / height) largest on the paper. */
    fun grid(perSheet: Int, width: Float, height: Float, shape: Float): Pair<Int, Int> =
        (1..perSheet).filter { perSheet % it == 0 }.map { it to perSheet / it }.maxByOrNull { (columns, rows) ->
            minOf(room(width, columns), room(height, rows) * shape)
        }!!

    private fun room(length: Float, parts: Int) = (length - 2 * EDGE - (parts - 1) * GAP) / parts

    /** The place of page [index] on its sheet, in reading order, measured from the top left. */
    fun cell(index: Int, columns: Int, rows: Int, width: Float, height: Float): Cell {
        val w = room(width, columns)
        val h = room(height, rows)
        return Cell(EDGE + index % columns * (w + GAP), EDGE + index / columns * (h + GAP), w, h)
    }

    /** Pages keep their shape and are centred in their place, with a thin line around each. */
    fun write(pdf: File, perSheet: Int, width: Float, height: Float, out: File, cancelled: () -> Boolean = { false }) {
        PageRender(pdf).use { pages ->
            val first = pages.draw(0, 100) ?: throw IOException("Cannot draw page")
            val shape = first.width / first.height.toFloat()
            first.recycle()
            val (columns, rows) = grid(perSheet, width, height, shape)
            PDDocument(PdfEngine.memory()).use { document ->
                for (sheet in 0 until count(pages.count, perSheet)) {
                    val page = PDPage(PDRectangle(width, height))
                    document.addPage(page)
                    PDPageContentStream(document, page).use { content ->
                        for (place in 0 until perSheet) {
                            val index = sheet * perSheet + place
                            if (index >= pages.count) break
                            if (cancelled()) return
                            val cell = cell(place, columns, rows, width, height)
                            val bitmap: Bitmap = pages.draw(index, (cell.width * PIXELS_PER_POINT).toInt())
                                ?: throw IOException("Cannot draw page")
                            bitmap.setHasAlpha(false)
                            val scale = minOf(cell.width / bitmap.width, cell.height / bitmap.height)
                            val w = bitmap.width * scale
                            val h = bitmap.height * scale
                            val x = cell.left + (cell.width - w) / 2
                            val y = height - cell.top - (cell.height + h) / 2
                            content.drawImage(JPEGFactory.createFromImage(document, bitmap, 0.9f), x, y, w, h)
                            bitmap.recycle()
                            content.setStrokingColor(170, 170, 170)
                            content.setLineWidth(0.5f)
                            content.addRect(x, y, w, h)
                            content.stroke()
                        }
                    }
                }
                document.save(out)
            }
        }
    }
}
