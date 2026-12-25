package com.bugbd.pdfocr.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Draws codes. Always black on white with a clear edge, also in dark mode, or scanners cannot read them. */
object CodeImage {
    private const val SIDE = 1024
    private val flat = setOf(
        BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93, BarcodeFormat.CODABAR,
        BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E, BarcodeFormat.ITF
    )

    /** The smallest pattern of squares or bars; null when the content does not fit this kind of code. */
    fun matrix(content: String, format: BarcodeFormat): BitMatrix? = try {
        val hints = mutableMapOf<EncodeHintType, Any>()
        when (format) {
            BarcodeFormat.QR_CODE -> {
                hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
                hints[EncodeHintType.ERROR_CORRECTION] = ErrorCorrectionLevel.M
                hints[EncodeHintType.MARGIN] = 4
            }
            in flat -> hints[EncodeHintType.MARGIN] = 20
            else -> hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        }
        if (content.isEmpty()) null
        else MultiFormatWriter().encode(content, format, if (format in flat) 1 else 0, if (format in flat) 1 else 0, hints)
    } catch (e: Exception) {
        // Too long, or letters this kind of code does not have.
        null
    }

    fun draw(content: String, format: BarcodeFormat): Bitmap? {
        val matrix = matrix(content, format) ?: return null
        val bars = format in flat
        // Whole pixels for every square, so the edges stay sharp.
        val scale = (SIDE / matrix.width).coerceAtLeast(if (bars) 2 else 1)
        val width = matrix.width * scale
        val barHeight = width * 2 / 5
        val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
            textSize = width / 16f
            val wide = measureText(content)
            if (wide > width * 0.9f) textSize *= width * 0.9f / wide
        }
        val edge = width / 20
        val height = if (bars) edge + barHeight + (letters.textSize * 1.8f).toInt() else matrix.height * scale
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val ink = Paint().apply { color = Color.BLACK }
        for (y in 0 until if (bars) 1 else matrix.height) for (x in 0 until matrix.width) if (matrix[x, y]) {
            val left = (x * scale).toFloat()
            if (bars) canvas.drawRect(left, edge.toFloat(), left + scale, (edge + barHeight).toFloat(), ink)
            else canvas.drawRect(left, (y * scale).toFloat(), left + scale, ((y + 1) * scale).toFloat(), ink)
        }
        if (bars) canvas.drawText(content, width / 2f, edge + barHeight + letters.textSize * 1.2f, letters)
        return bitmap
    }
}
