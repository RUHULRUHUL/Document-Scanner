package com.bugbd.pdfocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.helper.writeTextPdf
import com.bugbd.pdfocr.ocr.OcrFailedException
import com.bugbd.pdfocr.ocr.OcrLanguage
import com.bugbd.pdfocr.ocr.OcrProcessor
import com.bugbd.pdfocr.ocr.OcrResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs the real ML Kit models on generated pages. Needs Google Play services. */
@RunWith(AndroidJUnit4::class)
class OcrEndToEndTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(context.getExternalFilesDir(null), "ocr-test").apply { mkdirs() }

    private fun page(vararg lines: String) = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 64f; color = Color.BLACK }
        lines.forEachIndexed { i, line -> canvas.drawText(line, 100f, 200f + i * 140f, paint) }
    }

    private fun image(name: String, vararg lines: String): Uri {
        val file = File(out, "$name.png")
        file.outputStream().use { page(*lines).compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }

    private fun ocr(name: String, inputs: List<Uri>, vararg languages: OcrLanguage): Pair<OcrResult, String> {
        val result = runBlocking { OcrProcessor.run(context, inputs, languages.toList()) {} }
        val text = File(result.directory, OcrProcessor.TEXT_FILE).readText()
        File(out, "$name.txt").writeText(text)
        File(result.directory, OcrProcessor.PDF_FILE).copyTo(File(out, "$name-searchable.pdf"), overwrite = true)
        ParcelFileDescriptor.open(File(result.directory, OcrProcessor.PDF_FILE), ParcelFileDescriptor.MODE_READ_ONLY)
            .use { descriptor -> PdfRenderer(descriptor).use { assertEquals(result.pageCount, it.pageCount) } }
        Log.i("OcrE2E", "$name => ${text.replace("\n", " | ")}")
        return result to text
    }

    private fun check(name: String, language: OcrLanguage, line: String, expected: String) {
        val (_, text) = ocr(name, listOf(image(name, line)), language)
        assertTrue("$name read: $text", text.replace(" ", "").contains(expected.replace(" ", "")))
    }

    @Test fun english() = check("english", OcrLanguage.ENGLISH, "The quick brown fox jumps", "quick brown fox")
    @Test fun hindi() = check("hindi", OcrLanguage.HINDI, "भारत एक महान देश है", "भारत")
    @Test fun chineseSimplified() = check("zh-hans", OcrLanguage.CHINESE, "今天天气很好，我们学习汉语", "学习汉语")
    @Test fun chineseTraditional() = check("zh-hant", OcrLanguage.CHINESE, "今天天氣很好，我們學習漢語", "學習漢語")
    @Test fun japanese() = check("japanese", OcrLanguage.JAPANESE, "これは日本語の文章です", "日本語")
    @Test fun korean() = check("korean", OcrLanguage.KOREAN, "오늘은 날씨가 좋습니다", "날씨")

    /** Records what the Devanagari model really returns for Bengali script. */
    @Test fun bangla() = check("bangla", OcrLanguage.BANGLA, "আমার সোনার বাংলা", "বাংলা")

    /** Conjuncts, vowel signs, digits and punctuation. Character accuracy is logged. */
    @Test fun banglaAccuracy() {
        val lines = listOf(
            "বাংলাদেশের রাজধানী ঢাকা।", "শিক্ষার্থীরা বিদ্যালয়ে যাচ্ছে।",
            "মোট মূল্য: ১২৫০ টাকা মাত্র", "স্বাধীনতা দিবস ২৬ মার্চ", "Invoice No: 4587 রশিদ"
        )
        val (_, text) = ocr("bangla-long", listOf(image("bangla-long", *lines.toTypedArray())), OcrLanguage.BANGLA)
        val expected = lines.joinToString("").filterNot { it.isWhitespace() }
        val actual = text.filterNot { it.isWhitespace() }
        var row = IntArray(actual.length + 1) { it }
        for (i in 1..expected.length) {
            val next = IntArray(actual.length + 1)
            next[0] = i
            for (j in 1..actual.length) {
                val cost = if (expected[i - 1] == actual[j - 1]) 0 else 1
                next[j] = minOf(next[j - 1] + 1, row[j] + 1, row[j - 1] + cost)
            }
            row = next
        }
        val accuracy = 100 - row[actual.length] * 100 / expected.length
        Log.i("OcrE2E", "banglaAccuracy $accuracy%")
        assertTrue("accuracy $accuracy%: $text", accuracy >= 80)
    }

    @Test fun mixedLanguages() {
        val uri = image("mixed", "Hello World", "भारत महान देश", "これは日本語です")
        val (_, text) = ocr("mixed", listOf(uri), OcrLanguage.ENGLISH, OcrLanguage.HINDI, OcrLanguage.JAPANESE)
        listOf("Hello", "भारत", "日本語").forEach { assertTrue("missing $it in: $text", text.contains(it)) }
    }

    @Test fun multiPagePdfAndBatch() {
        val pdf = File(out, "scan.pdf")
        val document = PdfDocument()
        listOf("First page apple", "Second page banana", "Third page cherry").forEachIndexed { i, line ->
            val p = document.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            p.canvas.drawBitmap(page(line), null, android.graphics.Rect(0, 0, 595, 842), null)
            document.finishPage(p)
        }
        pdf.outputStream().use { document.writeTo(it) }
        document.close()
        val broken = File(out, "broken.pdf").apply { writeText("not a pdf") }

        val (result, text) = ocr(
            "batch", listOf(Uri.fromFile(pdf), Uri.fromFile(broken), image("extra", "Extra image mango")),
            OcrLanguage.ENGLISH
        )
        assertEquals(4, result.pageCount)
        assertEquals(1, result.problems.size)
        listOf("apple", "banana", "cherry", "mango", "--- Page 4 ---").forEach { assertTrue(text, text.contains(it)) }
    }

    @Test fun largeDocumentCompletes() {
        val uri = image("many", "Repeated page for memory check")
        val (result, _) = ocr("many", List(40) { uri }, OcrLanguage.ENGLISH)
        assertEquals(40, result.pageCount)
    }

    @Test fun corruptedFileGivesClearError() {
        val broken = File(out, "bad.png").apply { writeText("junk") }
        try {
            ocr("bad", listOf(Uri.fromFile(broken)), OcrLanguage.ENGLISH)
            fail("expected failure")
        } catch (e: OcrFailedException) {
            val reason = androidx.core.content.ContextCompat.getContextForLanguage(context).getString(R.string.error_unreadable)
            assertTrue(e.problems.single(), e.problems.single().contains(reason))
        }
    }

    @Test fun editedTextExportsAsPdf() {
        val file = File(out, "text.pdf")
        val rows = (1..200).joinToString("\n") { "row$it শিক্ষার্থী भारत" }
        file.outputStream().use { stream -> writeTextPdf(rows, stream) }
        // The system PDF engine must accept the file we produced.
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { assertTrue(it.pageCount > 1) }
        }
    }
}
