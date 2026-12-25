package com.bugbd.pdfocr

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.pdf.Compression
import com.bugbd.pdfocr.pdf.Crop
import com.bugbd.pdfocr.pdf.Orientation
import com.bugbd.pdfocr.pdf.PageRef
import com.bugbd.pdfocr.pdf.PaperSize
import com.bugbd.pdfocr.pdf.PdfEngine
import com.bugbd.pdfocr.pdf.PdfInfo
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Each result is read back with Android's own PDF reader, standing in for another PDF app. */
@RunWith(AndroidJUnit4::class)
class PdfEngineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val work = File(context.cacheDir, "pdf-test").apply { mkdirs() }
    private fun file(name: String) = File(work, name)

    @Before fun setUp() = PdfEngine.init(context)

    @After fun clean() {
        work.deleteRecursively()
    }

    private fun text(name: String, vararg pages: String) = file(name).also { out ->
        PDDocument().use { document ->
            for (words in pages) {
                val page = PDPage(PDRectangle(300f, 400f))
                document.addPage(page)
                PDPageContentStream(document, page).use {
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 18f)
                    it.newLineAtOffset(40f, 300f)
                    it.showText(words)
                    it.endText()
                }
            }
            document.save(out)
        }
    }

    private fun sizes(pdf: File): List<Pair<Int, Int>> =
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                (0 until renderer.pageCount).map { i -> renderer.openPage(i).use { it.width to it.height } }
            }
        }

    @Test fun pagesCanBeJoinedRepeatedTurnedAndCut() {
        val a = text("a.pdf", "alpha one", "alpha two")
        val b = text("b.pdf", "beta")
        val out = file("out.pdf")
        PdfEngine.build(
            listOf(PageRef(b, 0), PageRef(a, 1, rotate = 90), PageRef(a, 0, crop = Crop(left = 0.5f)), PageRef(b, 0)),
            out
        )
        assertEquals(listOf(300 to 400, 400 to 300, 150 to 400, 300 to 400), sizes(out))
        assertEquals(listOf(0, 3), PdfEngine.search(out, "beta").map { it.page })
    }

    @Test fun searchPlacesTheMatchOnThePage() {
        val pdf = text("s.pdf", "nothing", "the Total amount due")
        val hit = PdfEngine.search(pdf, "total amount").single()
        assertEquals(1, hit.page)
        assertTrue(hit.rect.left in 0.1f..0.35f && hit.rect.top in 0.15f..0.3f && hit.rect.right > hit.rect.left)
    }

    @Test fun passwordIsAddedAndRemoved() {
        val pdf = text("p.pdf", "secret")
        val locked = file("locked.pdf")
        PdfEngine.protect(pdf, "pass1234", locked)
        assertTrue(PdfEngine.isProtected(locked))
        assertFalse(PdfEngine.unlock(locked, "wrong", file("no.pdf")))
        assertTrue(PdfEngine.unlock(locked, "pass1234", file("open.pdf")))
        assertFalse(PdfEngine.isProtected(file("open.pdf")))
        assertEquals(1, sizes(file("open.pdf")).size)
    }

    @Test fun picturesBecomePagesAndCompressSmaller() {
        val bitmap = Bitmap.createBitmap(2000, 1500, Bitmap.Config.ARGB_8888)
        val random = java.util.Random(1)
        for (x in 0 until 2000 step 4) for (y in 0 until 1500 step 4) {
            bitmap.setPixel(x, y, Color.rgb(random.nextInt(255), random.nextInt(255), random.nextInt(255)))
        }
        val picture = file("n.png").also { out -> out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val pdf = file("i.pdf")
        PdfEngine.imagesToPdf(context, listOf(Uri.fromFile(picture)), PaperSize.A4, Orientation.AUTO, 24f, pdf)
        assertEquals(listOf(842 to 595), sizes(pdf))
        val small = file("small.pdf")
        PdfEngine.compress(pdf, Compression.SMALL, small)
        assertTrue("${small.length()} of ${pdf.length()}", small.length() < pdf.length() / 2)
        assertEquals(1, sizes(small).size)
    }

    @Test fun stampsAndDetailsAreSaved() {
        val pdf = text("w.pdf", "one", "two")
        val stamped = file("stamped.pdf")
        PdfEngine.stamp(pdf, "গোপনীয় DRAFT", true, stamped)
        assertEquals(2, sizes(stamped).size)
        assertEquals(1, PdfEngine.search(stamped, "2 / 2").size)
        val named = file("named.pdf")
        PdfEngine.setInfo(stamped, PdfInfo("বিল", "Me", "", "a, b"), named)
        assertEquals(PdfInfo("বিল", "Me", "", "a, b"), PdfEngine.info(named))
    }
}
