package com.bugbd.pdfocr.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import com.bugbd.pdfocr.library.TextIndex
import com.bugbd.pdfocr.ocr.OcrEngine
import com.bugbd.pdfocr.ocr.openPageSource
import com.bugbd.pdfocr.pdf.PageRender
import com.bugbd.pdfocr.pdf.PdfEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.sqrt

/** Turns the pages of a PDF, or pictures, into other kinds of file. Call from a background thread. */
object Converter {
    private const val PICTURE_SIDE = 2000
    private const val MAX_LONG_PIXELS = 24_000_000.0
    const val MAX_PAGES = 100

    /** Words on every page: from the PDF's own text where it has some, otherwise read from the picture. */
    suspend fun words(context: Context, sources: List<Uri>): List<List<Box>> {
        var engine: OcrEngine? = null
        val pages = mutableListOf<List<Box>>()
        try {
            for (uri in sources) {
                val pdf = uri.takeIf { it.scheme == "file" && it.path.orEmpty().endsWith(".pdf", true) }?.path?.let(::File)
                openPageSource(context.contentResolver, uri).use { source ->
                    for (index in 0 until source.pageCount) {
                        if (pages.size >= MAX_PAGES) throw IOException("Too many pages")
                        val typed = pdf?.let { PdfEngine.words(it, index) }.orEmpty()
                        if (typed.isNotEmpty()) {
                            pages += typed
                            continue
                        }
                        val reader = engine ?: TextIndex.engine(context).also {
                            engine = it
                            it.prepare {}
                        }
                        val bitmap = source.load(index).bitmap
                        try {
                            pages += reader.words(bitmap)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        } finally {
            engine?.close()
        }
        if (pages.all { it.isEmpty() }) throw IOException("No text found")
        return pages
    }

    suspend fun toWord(context: Context, sources: List<Uri>, out: File) =
        Ooxml.writeDocx(out, words(context, sources).map(Layout::paragraphs))

    suspend fun toExcel(context: Context, sources: List<Uri>, out: File) =
        Ooxml.writeXlsx(out, words(context, sources).map(Layout::table))

    suspend fun toText(context: Context, sources: List<Uri>, out: File) =
        out.writeText(words(context, sources).joinToString("\n\n") { Layout.paragraphs(it).joinToString("\n\n") })

    private fun picture(renderer: PageRender, index: Int): Bitmap =
        renderer.draw(index, 1600) ?: throw IOException("Cannot draw page")

    /** One picture file for each page, handed to [save] as it is made. */
    suspend fun toImages(pdf: File, png: Boolean, temp: () -> File, save: suspend (File, Int) -> Unit): Int =
        PageRender(pdf).use { renderer ->
            if (renderer.count > MAX_PAGES) throw IOException("Too many pages")
            for (index in 0 until renderer.count) {
                val bitmap = picture(renderer, index)
                val file = temp()
                file.outputStream().use {
                    bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it)
                }
                bitmap.recycle()
                save(file, index + 1)
            }
            renderer.count
        }

    fun toSlides(pdf: File, out: File) = PageRender(pdf).use { renderer ->
        if (renderer.count > MAX_PAGES) throw IOException("Too many pages")
        Ooxml.writePptx(out, (0 until renderer.count).map { index ->
            val bitmap = picture(renderer, index)
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
            SlidePicture(bytes, bitmap.width, bitmap.height).also { bitmap.recycle() }
        })
    }

    /** All pages one under another. Long documents are made narrower so they still fit in memory. */
    fun toLongImage(pdf: File, out: File) = PageRender(pdf).use { renderer ->
        if (renderer.count > MAX_PAGES) throw IOException("Too many pages")
        val gap = 8
        val ratios = (0 until renderer.count).map { index ->
            val small = renderer.draw(index, 100)!!
            (small.height / 100.0).also { small.recycle() }
        }
        val width = minOf(1080.0, sqrt(MAX_LONG_PIXELS / ratios.sum())).toInt()
        val heights = ratios.map { (width * it).toInt().coerceAtLeast(1) }
        val long = Bitmap.createBitmap(width, heights.sum() + gap * (renderer.count - 1), Bitmap.Config.RGB_565)
        val canvas = Canvas(long).apply { drawColor(Color.GRAY) }
        var y = 0
        heights.forEachIndexed { index, height ->
            val page = renderer.draw(index, width)!!
            canvas.drawBitmap(page, null, android.graphics.Rect(0, y, width, y + height), null)
            page.recycle()
            y += height + gap
        }
        out.outputStream().use { long.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        long.recycle()
    }
}
