package com.bugbd.pdfocr.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import java.io.File
import java.io.IOException
import kotlin.math.hypot

const val EXPORT_SIDE = 2200
const val PREVIEW_SIDE = 1100
const val THUMB_SIDE = 320

/** The original image, no larger than [maxSide] on its longer side. */
fun decodeOriginal(file: File, maxSide: Int): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0) throw IOException("Unreadable page")
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: throw IOException("Unreadable page")
    val scale = maxSide.toFloat() / maxOf(decoded.width, decoded.height)
    if (scale >= 1) return decoded
    val scaled = Bitmap.createScaledBitmap(
        decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true
    )
    decoded.recycle()
    return scaled
}

/** Straightens the chosen corners into a rectangle. */
private fun crop(source: Bitmap, corners: List<Float>): Bitmap {
    if (corners == FULL_PAGE) return source
    val points = FloatArray(8) { corners[it] * if (it % 2 == 0) source.width else source.height }
    fun side(a: Int, b: Int) = hypot(points[a * 2] - points[b * 2], points[a * 2 + 1] - points[b * 2 + 1])
    val width = maxOf(side(0, 1), side(3, 2)).toInt().coerceIn(1, source.width * 2)
    val height = maxOf(side(0, 3), side(1, 2)).toInt().coerceIn(1, source.height * 2)
    val target = floatArrayOf(0f, 0f, width.toFloat(), 0f, width.toFloat(), height.toFloat(), 0f, height.toFloat())
    val matrix = Matrix().apply { setPolyToPoly(points, 0, target, 0, 4) }
    val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    Canvas(result).apply {
        drawColor(Color.WHITE)
        drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
    source.recycle()
    return result
}

private fun rotate(source: Bitmap, degrees: Int): Bitmap {
    if (degrees % 360 == 0) return source
    val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
    val result = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    if (result !== source) source.recycle()
    return result
}

private fun erased(source: Bitmap, dabs: List<Float>): Bitmap {
    if (dabs.isEmpty()) return source
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    source.recycle()
    Filters.erase(pixels, width, height, dabs)
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

/** The finished page as the user sees it: cropped, rotated, filtered and adjusted. */
fun renderPage(original: File, edit: PageEdit, maxSide: Int): Bitmap {
    val shaped = rotate(crop(erased(decodeOriginal(original, maxSide), edit.erase), edit.crop), edit.rotation)
    val width = shaped.width
    val height = shaped.height
    val pixels = IntArray(width * height)
    shaped.getPixels(pixels, 0, width, 0, 0, width, height)
    shaped.recycle()
    Filters.apply(pixels, width, height, edit)
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
