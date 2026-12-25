package com.bugbd.pdfocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.convert.Block
import com.bugbd.pdfocr.convert.Converter
import com.bugbd.pdfocr.convert.OfficePdf
import com.bugbd.pdfocr.convert.Ooxml
import com.bugbd.pdfocr.pdf.PdfEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ConvertPhoneTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val work = File(context.cacheDir, "convert-test").apply { mkdirs() }
    private fun file(name: String) = File(work, name)

    @Before fun setUp() = PdfEngine.init(context)

    @After fun clean() {
        work.deleteRecursively()
    }

    @Test fun officeFilesBecomePdfAndBack() = runBlocking {
        val word = file("a.docx")
        Ooxml.writeDocx(word, listOf(listOf("Quarterly report", "বাংলা লেখা এখানে", "word ".repeat(2000)), listOf("Last page")))
        val pdf = file("a.pdf")
        OfficePdf.convert(word, "docx", pdf)
        assertTrue(PdfEngine.pageCount(pdf) >= 3)
        assertEquals(1, PdfEngine.search(pdf, "Quarterly").size)

        // The PDF's own words are used, so no recognition is needed.
        val again = file("b.docx")
        Converter.toWord(context, listOf(Uri.fromFile(pdf)), again)
        val text = Ooxml.readDocx(again).filterIsInstance<Block.Text>().joinToString(" ") { it.text }
        assertTrue(text.take(200), "Quarterly report" in text && "Last page" in text)

        val sheet = file("c.xlsx")
        Ooxml.writeXlsx(sheet, listOf(listOf(listOf("Item", "Total"), listOf("Pen", "12"))))
        OfficePdf.convert(sheet, "xlsx", file("c.pdf"))
        assertEquals(1, PdfEngine.search(file("c.pdf"), "Pen").size)

        val slides = file("d.pptx")
        Converter.toSlides(pdf, slides)
        assertEquals(PdfEngine.pageCount(pdf), Ooxml.readPptx(slides).size)
        OfficePdf.convert(slides, "pptx", file("d.pdf"))

        Converter.toLongImage(pdf, file("long.jpg"))
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file("long.jpg").path, bounds)
        assertTrue(bounds.outHeight > bounds.outWidth * 3)
        var pictures = 0
        Converter.toImages(pdf, false, { file("p${pictures}.jpg") }) { _, _ -> pictures++ }
        assertEquals(PdfEngine.pageCount(pdf), pictures)
    }

    @Test fun aPictureOfATableBecomesColumns() = runBlocking {
        val bitmap = Bitmap.createBitmap(1400, 700, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 56f; color = Color.BLACK }
        listOf(listOf("Item", "Quantity", "Price"), listOf("Notebook", "4", "250"), listOf("Marker", "12", "90"))
            .forEachIndexed { r, row ->
                row.forEachIndexed { c, value -> canvas.drawText(value, 80f + c * 480f, 150f + r * 160f, paint) }
            }
        val picture = file("table.png").also { out -> out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val sheet = file("table.xlsx")
        Converter.toExcel(context, listOf(Uri.fromFile(picture)), sheet)
        val rows = Ooxml.readXlsx(sheet).single().rows
        assertEquals(rows.toString(), listOf("Notebook", "4", "250"), rows[1])
        assertEquals(rows.toString(), 3, rows.size)
    }
}
