package com.bugbd.pdfocr.ocr

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

private const val JPEG_QUALITY = 82

fun SearchablePdfWriter.addPage(bitmap: Bitmap, widthPt: Int, heightPt: Int, lines: List<OcrLine>) {
    val jpeg = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, jpeg)
    addPage(jpeg.toByteArray(), bitmap.width, bitmap.height, widthPt, heightPt, lines)
}
