package com.bugbd.pdfocr.helper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.bugbd.pdfocr.ocr.OcrLine
import com.bugbd.pdfocr.ocr.SearchablePdfWriter
import com.bugbd.pdfocr.ocr.addPage
import java.io.OutputStream

private const val PAGE_WIDTH = 595
private const val PAGE_HEIGHT = 842
private const val MARGIN = 40
private const val SCALE = 2

/**
 * Lays plain text out on A4 pages, breaking only between lines. Each page is drawn by Android (so
 * every script is shaped correctly) with the exact text stored behind it for search and copy.
 */
fun writeTextPdf(text: String, output: OutputStream) {
    val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = 12f * SCALE
        typeface = Typeface.SANS_SERIF
    }
    val margin = MARGIN * SCALE
    val width = PAGE_WIDTH * SCALE
    val height = PAGE_HEIGHT * SCALE
    @Suppress("DEPRECATION")
    val layout = StaticLayout(text, paint, width - 2 * margin, Layout.Alignment.ALIGN_NORMAL, 1f, 4f * SCALE, false)
    val usable = height - 2 * margin
    val pdf = SearchablePdfWriter(output)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    try {
        var first = 0
        do {
            val top = layout.getLineTop(first)
            var end = first + 1
            while (end < layout.lineCount && layout.getLineBottom(end) - top <= usable) end++
            bitmap.eraseColor(Color.WHITE)
            val canvas = Canvas(bitmap)
            canvas.translate(margin.toFloat(), (margin - top).toFloat())
            canvas.clipRect(0, top, width - 2 * margin, layout.getLineBottom(end - 1))
            layout.draw(canvas)
            val lines = (first until end).map { i ->
                OcrLine(
                    text.substring(layout.getLineStart(i), layout.getLineVisibleEnd(i)),
                    margin + layout.getLineLeft(i).toInt(),
                    margin + layout.getLineTop(i) - top,
                    margin + layout.getLineRight(i).toInt(),
                    margin + layout.getLineBottom(i) - top,
                    1f, 0
                )
            }
            pdf.addPage(bitmap, PAGE_WIDTH, PAGE_HEIGHT, lines)
            first = end
        } while (first < layout.lineCount)
        pdf.finish()
    } finally {
        bitmap.recycle()
    }
}
