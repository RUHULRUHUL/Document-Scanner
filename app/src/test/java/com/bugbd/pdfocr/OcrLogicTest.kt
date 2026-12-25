package com.bugbd.pdfocr

import com.bugbd.pdfocr.ocr.ModelUnavailableException
import com.bugbd.pdfocr.ocr.OcrLanguage
import com.bugbd.pdfocr.ocr.OcrLayout
import com.bugbd.pdfocr.ocr.OcrLine
import com.bugbd.pdfocr.ocr.OcrProcessor
import com.bugbd.pdfocr.ocr.OcrScript
import com.bugbd.pdfocr.ocr.SearchablePdfWriter
import com.bugbd.pdfocr.ocr.ocrErrorRes
import com.bugbd.pdfocr.ocr.scriptsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.InflaterInputStream

class OcrLogicTest {
    private fun line(text: String, left: Int, top: Int, block: Int, confidence: Float = 0.9f) =
        OcrLine(text, left, top, left + 200, top + 30, confidence, block)

    @Test
    fun keepsParagraphsAndReadingOrder() {
        val lines = listOf(line("second", 0, 200, 1), line("b", 0, 40, 0), line("a", 0, 0, 0))
        assertEquals("a\nb\n\nsecond", OcrLayout.toText(lines))
    }

    @Test
    fun sideBySideBlocksReadLeftToRight() {
        val lines = listOf(line("right", 500, 0, 0), line("left", 0, 5, 1))
        assertEquals("left\n\nright", OcrLayout.toText(lines))
    }

    @Test
    fun mergePrefersTheScriptSpecificReading() {
        val hindiModel = listOf(line("नमस्ते", 0, 0, 0, 0.7f), line("Hello", 0, 100, 1, 0.9f))
        val japaneseModel = listOf(line("THR", 0, 2, 0, 0.8f), line("Hell0", 0, 101, 1, 0.4f), line("日本", 0, 200, 2))
        val merged = OcrLayout.merge(listOf(hindiModel, japaneseModel))
        assertEquals("नमस्ते\n\nHello\n\n日本", OcrLayout.toText(merged))
    }

    @Test
    fun selectsOnlyTheNeededModels() {
        assertEquals(listOf(OcrScript.LATIN), scriptsFor(listOf(OcrLanguage.ENGLISH)))
        assertEquals(
            listOf(OcrScript.DEVANAGARI, OcrScript.JAPANESE),
            scriptsFor(listOf(OcrLanguage.ENGLISH, OcrLanguage.BANGLA, OcrLanguage.HINDI, OcrLanguage.JAPANESE))
        )
    }

    @Test
    fun marksPagesOnlyForMultiPageText() {
        assertEquals("x", OcrProcessor.joinPages(listOf("x")))
        assertEquals("--- Page 1 ---\nx\n\n--- Page 2 ---\ny", OcrProcessor.joinPages(listOf("x", "y")))
    }

    @Test
    fun searchablePdfStoresExactUnicodeAndValidOffsets() {
        val bytes = ByteArrayOutputStream()
        val pdf = SearchablePdfWriter(bytes)
        pdf.addPage(byteArrayOf(1, 2, 3), 100, 100, 595, 842, listOf(line("শিক্ষা", 0, 0, 0)))
        pdf.finish()
        val raw = String(bytes.toByteArray(), Charsets.ISO_8859_1)
        val xref = raw.substringAfterLast("startxref\n").substringBefore('\n').toInt()
        assertTrue(raw.startsWith("xref", xref))
        Regex("(\\d{10}) 00000 n").findAll(raw).forEachIndexed { index, match ->
            assertTrue(raw.startsWith("${index + 1} 0 obj", match.groupValues[1].toInt()))
        }
        val content = raw.substringAfter("8 0 obj").substringAfter("stream\n").substringBefore("\nendstream")
        val inflated = InflaterInputStream(content.toByteArray(Charsets.ISO_8859_1).inputStream()).readBytes()
        val hex = "শিক্ষা".map { "%04X".format(it.code) }.joinToString("")
        assertTrue(String(inflated).contains("<$hex> Tj"))
    }

    @Test
    fun explainsFailures() {
        assertEquals(R.string.error_model_unavailable, ocrErrorRes(ModelUnavailableException()))
        assertEquals(R.string.error_storage, ocrErrorRes(IOException("write failed: ENOSPC")))
        assertEquals(R.string.error_unreadable, ocrErrorRes(IOException("bad")))
        assertEquals(R.string.error_protected, ocrErrorRes(SecurityException()))
    }
}
