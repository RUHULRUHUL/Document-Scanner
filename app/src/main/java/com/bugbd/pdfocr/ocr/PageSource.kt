package com.bugbd.pdfocr.ocr

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.Closeable
import java.io.IOException

private const val MAX_SIDE_PX = 2200
private const val A4_WIDTH_PT = 595

class Page(val bitmap: Bitmap, val widthPt: Int, val heightPt: Int)

/** Pages of one input file, rendered one at a time so large documents stay within memory. */
interface PageSource : Closeable {
    val pageCount: Int
    fun load(index: Int): Page
}

fun openPageSource(resolver: ContentResolver, uri: Uri): PageSource {
    val type = resolver.getType(uri)
    val isPdf = type == "application/pdf" || (type == null && uri.toString().endsWith(".pdf", true))
    return if (isPdf) PdfPageSource(resolver, uri) else ImagePageSource(resolver, uri)
}

private class PdfPageSource(resolver: ContentResolver, uri: Uri) : PageSource {
    private val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("Cannot open file")
    private val renderer = try {
        PdfRenderer(descriptor)
    } catch (e: Exception) {
        descriptor.close()
        throw e
    }

    override val pageCount get() = renderer.pageCount

    override fun load(index: Int): Page = renderer.openPage(index).use { page ->
        val scale = MAX_SIDE_PX.toFloat() / maxOf(page.width, page.height)
        val bitmap = Bitmap.createBitmap(
            (page.width * scale).toInt().coerceAtLeast(1),
            (page.height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
        Page(bitmap, page.width, page.height)
    }

    override fun close() {
        renderer.close()
        descriptor.close()
    }
}

private class ImagePageSource(private val resolver: ContentResolver, private val uri: Uri) : PageSource {
    override val pageCount = 1

    private fun open() = resolver.openInputStream(uri) ?: throw IOException("Cannot open file")

    override fun load(index: Int): Page {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Unsupported or damaged image")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE_PX) sample *= 2
        val decoded = open().use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IOException("Unsupported or damaged image")

        val exif = open().use { ExifInterface(it) }
        val scale = minOf(1f, MAX_SIDE_PX.toFloat() / maxOf(decoded.width, decoded.height))
        val matrix = Matrix()
        matrix.postScale(if (exif.isFlipped) -scale else scale, scale)
        matrix.postRotate(exif.rotationDegrees.toFloat())
        val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)

        // Flatten transparency onto white so the hidden text layer never shows through.
        val flat = Bitmap.createBitmap(upright.width, upright.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(upright, 0f, 0f, null)
        }
        if (upright !== decoded) upright.recycle()
        decoded.recycle()
        val heightPt = (A4_WIDTH_PT.toLong() * flat.height / flat.width).toInt().coerceAtLeast(1)
        return Page(flat, A4_WIDTH_PT, heightPt)
    }

    override fun close() = Unit
}
