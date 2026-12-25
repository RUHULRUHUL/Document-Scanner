package com.bugbd.pdfocr

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.pdf.PageRender
import com.bugbd.pdfocr.pdf.PdfEngine
import com.bugbd.pdfocr.pdfedit.Area
import com.bugbd.pdfocr.pdfedit.EditState
import com.bugbd.pdfocr.pdfedit.FieldKind
import com.bugbd.pdfocr.pdfedit.Mark
import com.bugbd.pdfocr.pdfedit.MarkKind
import com.bugbd.pdfocr.pdfedit.MarkMath
import com.bugbd.pdfocr.pdfedit.PdfEditor
import com.bugbd.pdfocr.pdfedit.PrivateInfo
import com.bugbd.pdfocr.pdfedit.TextArt
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentNameDictionary
import com.tom_roush.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceEntry
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Results are looked at through Android's own PDF reader, standing in for another PDF app. */
@RunWith(AndroidJUnit4::class)
class PdfEditorTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val work = File(context.cacheDir, "pdf-editor-test").apply { mkdirs() }
    private fun file(name: String) = File(work, name)
    private val none: (String) -> Bitmap? = { null }

    @Before fun setUp() = PdfEngine.init(context)

    @After fun clean() {
        work.deleteRecursively()
    }

    private fun PDPageContentStream.write(text: String, x: Float, y: Float) {
        beginText()
        setFont(PDType1Font.HELVETICA, 18f)
        newLineAtOffset(x, y)
        showText(text)
        endText()
    }

    private fun save(source: File, state: EditState, pictures: (String) -> Bitmap? = none): File {
        val before = source.readBytes()
        val out = file("out-${System.nanoTime()}.pdf")
        PdfEditor.save(source, state, pictures, { File.createTempFile("temp", ".pdf", work) }, out)
        assertArrayEquals("The original must not change", before, source.readBytes())
        return out
    }

    /** One pixel per point. */
    private fun look(pdf: File, page: Int = 0): Bitmap = PageRender(pdf).use {
        it.draw(page, PdfEngine.pageSizes(pdf)[page].width.toInt())!!
    }

    private fun isNear(expected: Int, actual: Int) = listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)
        .all { kotlin.math.abs(it(expected) - it(actual)) < 40 }

    private fun assertColor(expected: Int, image: Bitmap, x: Int, y: Int) = assertTrue(
        "At $x,$y: ${Integer.toHexString(image.getPixel(x, y))} instead of ${Integer.toHexString(expected)}",
        isNear(expected, image.getPixel(x, y))
    )

    /** Turned and with cut edges, the hardest page to hit the right place on. */
    private fun turned(rotation: Int) = file("turned$rotation.pdf").also { out ->
        PDDocument().use { document ->
            val page = PDPage(PDRectangle(300f, 400f))
            page.cropBox = PDRectangle(20f, 30f, 260f, 340f)
            page.rotation = rotation
            document.addPage(page)
            PDPageContentStream(document, page).use { it.write("hello world", 60f, 300f) }
            document.save(out)
        }
    }

    @Test fun marksLandWhereTheyWerePutOnTurnedPages() {
        for (rotation in listOf(0, 90, 180, 270)) {
            val source = turned(rotation)
            val picture = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.BLUE)
                for (x in 0 until 20) for (y in 0 until 10) setPixel(x, y, Color.GREEN)
            }
            val (area, points) = MarkMath.fromPoints(listOf(20f, 200f, 120f, 200f))
            val marks = listOf(
                Mark(1, 0, MarkKind.PICTURE, Area(150f, 200f, 190f, 240f), 0, picture = "p"),
                Mark(2, 0, MarkKind.PEN, area, Color.RED, 6f, points),
                Mark(3, 0, MarkKind.RECTANGLE, Area(20f, 210f, 60f, 230f), Color.MAGENTA, 4f)
            )
            val image = look(save(source, EditState(marks)) { picture })
            assertColor(Color.GREEN, image, 170, 210)
            assertColor(Color.BLUE, image, 170, 230)
            assertColor(Color.RED, image, 70, 200)
            assertColor(Color.MAGENTA, image, 40, 210)
            assertColor(Color.WHITE, image, 40, 220)
        }
    }

    @Test fun wordsAndSearchHitsAreWhereTheTextIsSeen() {
        for (rotation in listOf(0, 90, 180, 270)) {
            val source = turned(rotation)
            val image = look(source)
            val word = PdfEngine.shownWords(source, 0).single { it.text == "world" }
            val hit = PdfEngine.search(source, "world").single().rect
            val found = Area(hit.left * image.width, hit.top * image.height, hit.right * image.width, hit.bottom * image.height)
            for (area in listOf(Area(word.left, word.top, word.right, word.bottom), found)) {
                fun dark(within: (Int, Int) -> Boolean): Int {
                    var count = 0
                    for (x in 0 until image.width) for (y in 0 until image.height) {
                        if (within(x, y) && Color.red(image.getPixel(x, y)) < 128) count++
                    }
                    return count
                }
                val inside = dark { x, y -> area.contains(x.toFloat(), y.toFloat()) }
                val all = dark { _, _ -> true }
                assertTrue("rotation $rotation: $inside of $all in $area", inside > all * 0.4 && inside < all * 0.7)
            }
        }
    }

    @Test fun highlightLeavesTheTextReadable() {
        val source = turned(0)
        val words = PdfEngine.shownWords(source, 0)
        val (area, points) = MarkMath.fromLines(MarkMath.textBetween(words, words[0].left, words[0].top, words[1].right, words[1].top))
        val out = save(source, EditState(listOf(Mark(1, 0, MarkKind.HIGHLIGHT, area, Color.YELLOW, points = points))))
        val image = look(out)
        assertColor(Color.YELLOW, image, ((words[0].right + words[1].left) / 2).toInt(), area.centerY.toInt())
        var dark = 0
        for (x in area.left.toInt()..area.right.toInt()) for (y in area.top.toInt()..area.bottom.toInt()) {
            if (Color.red(image.getPixel(x, y)) < 100) dark++
        }
        assertTrue("$dark", dark > 50)
        assertEquals(1, PdfEngine.search(out, "hello world").size)
    }

    @Test fun banglaTextIsDrawnInItsPlace() {
        val mark = TextArt.mark(1, 0, "আমার বাংলা", Color.RED, 24f, 30f, 200f, 200f)
        assertEquals(24f, TextArt.size(mark), 0.5f)
        val image = look(save(turned(0), EditState(listOf(mark))))
        var red = 0
        for (x in mark.area.left.toInt()..mark.area.right.toInt()) for (y in mark.area.top.toInt()..mark.area.bottom.toInt()) {
            val pixel = image.getPixel(x, y)
            if (Color.red(pixel) > 180 && Color.green(pixel) < 130) red++
        }
        assertTrue("$red", red > 60)
    }

    private fun form() = file("form.pdf").also { out ->
        PDDocument().use { document ->
            val page = PDPage(PDRectangle(300f, 400f))
            document.addPage(page)
            PDPageContentStream(document, page).use { it.write("Form", 20f, 370f) }
            val form = PDAcroForm(document)
            document.documentCatalog.acroForm = form
            form.defaultResources = PDResources().apply { put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA) }
            form.defaultAppearance = "/Helv 12 Tf 0 g"
            fun text(name: String, y: Float) = PDTextField(form).apply {
                partialName = name
                form.fields.add(this)
                widgets[0].rectangle = PDRectangle(20f, y, 200f, 20f)
                widgets[0].page = page
                widgets[0].isPrinted = true
                page.annotations.add(widgets[0])
            }
            text("name", 300f)
            text("city", 260f)
            val tick = PDCheckBox(form).apply { partialName = "agree" }
            form.fields.add(tick)
            tick.widgets[0].apply {
                rectangle = PDRectangle(20f, 220f, 20f, 20f)
                this.page = page
                isPrinted = true
                fun look(filled: Boolean) = PDAppearanceStream(document).apply {
                    bBox = PDRectangle(20f, 20f)
                    resources = PDResources()
                    PDPageContentStream(document, this).use {
                        it.setNonStrokingColor(0, 0, 0)
                        if (filled) { it.addRect(2f, 2f, 16f, 16f); it.fill() }
                    }
                }
                val looks = com.tom_roush.pdfbox.cos.COSDictionary()
                looks.setItem(COSName.getPDFName("Yes"), look(true))
                looks.setItem(COSName.getPDFName("Off"), look(false))
                appearance = PDAppearanceDictionary().apply { normalAppearance = PDAppearanceEntry(looks) }
                setAppearanceState("Off")
                page.annotations.add(this)
            }
            document.save(out)
        }
    }

    @Test fun formsAreFilledAlsoInBangla() {
        val source = form()
        val fields = PdfEditor.fields(source).associateBy { it.name }
        assertEquals(setOf("name", "city", "agree"), fields.keys)
        assertEquals(FieldKind.TICK, fields.getValue("agree").kind)
        assertEquals(Area(20f, 80f, 220f, 100f), fields.getValue("name").area)
        val out = save(source, EditState(fields = mapOf("name" to "Rahim", "city" to "ঢাকা", "agree" to "Yes")))
        val after = PdfEditor.fields(out).associateBy { it.name }
        assertEquals("Rahim", after.getValue("name").value)
        assertEquals("Yes", after.getValue("agree").value)
        assertFalse("Bangla is drawn on the page instead", "city" in after)
        val image = look(out)
        fun ink(area: Area): Int {
            var dark = 0
            for (x in area.left.toInt() + 2 until area.right.toInt() - 2) for (y in area.top.toInt() + 2 until area.bottom.toInt() - 2) {
                if (Color.red(image.getPixel(x, y)) < 140) dark++
            }
            return dark
        }
        assertTrue(ink(fields.getValue("name").area) > 20)
        assertTrue(ink(fields.getValue("city").area) > 20)
        assertTrue(ink(fields.getValue("agree").area) > 100)
    }

    /** Everything in the file that could hold text, unpacked. */
    private fun everything(pdf: File): String = PDDocument.load(pdf).use { document ->
        buildString {
            append(String(pdf.readBytes(), Charsets.ISO_8859_1))
            for (item in document.document.objects) {
                val value = item.`object`
                if (value is COSStream) append(String(value.createInputStream().readBytes(), Charsets.ISO_8859_1))
                (value as? com.tom_roush.pdfbox.cos.COSDictionary)?.entrySet()?.forEach {
                    (it.value as? COSString)?.let { text -> append(text.string).append('\n') }
                }
                (value as? com.tom_roush.pdfbox.cos.COSArray)?.forEach { (it as? COSString)?.let { s -> append(s.string).append('\n') } }
            }
        }
    }

    @Test fun redactedContentIsNowhereInTheFile() {
        val secret = "SECRET7788"
        val source = file("secret.pdf")
        PDDocument().use { document ->
            val first = PDPage(PDRectangle(300f, 400f))
            val second = PDPage(PDRectangle(300f, 400f))
            document.addPage(first)
            document.addPage(second)
            // One list of pictures for both pages, as many scanners write it.
            val shared = PDResources()
            first.resources = shared
            second.resources = shared
            val scan = Bitmap.createBitmap(37, 41, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
            PDPageContentStream(document, first).use {
                it.write("$secret and public", 40f, 300f)
                it.drawImage(LosslessFactory.createFromImage(document, scan), 40f, 100f)
            }
            PDPageContentStream(document, second).use { it.write("other page", 40f, 300f) }
            second.annotations = listOf(PDAnnotationLink().apply {
                rectangle = PDRectangle(0f, 0f, 50f, 50f)
                action = PDActionGoTo().apply { destination = PDPageFitDestination().apply { page = first } }
            })
            document.documentInformation.title = secret
            document.documentCatalog.documentOutline = PDDocumentOutline().apply {
                addLast(PDOutlineItem().apply { title = secret; setDestination(first) })
            }
            val form = PDAcroForm(document)
            form.defaultResources = PDResources().apply { put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA) }
            form.defaultAppearance = "/Helv 12 Tf 0 g"
            document.documentCatalog.acroForm = form
            PDTextField(form).apply {
                partialName = "id"
                form.fields.add(this)
                widgets[0].rectangle = PDRectangle(40f, 200f, 200f, 20f)
                widgets[0].page = first
                first.annotations = listOf(widgets[0])
                value = secret
            }
            document.documentCatalog.names = PDDocumentNameDictionary(document.documentCatalog).apply {
                embeddedFiles = PDEmbeddedFilesNameTreeNode().apply {
                    names = mapOf("note" to PDComplexFileSpecification().apply {
                        file = "note.txt"
                        embeddedFile = PDEmbeddedFile(document, secret.byteInputStream())
                    })
                }
            }
            document.save(source)
        }
        assertTrue(everything(source).contains(secret))

        val word = PdfEngine.shownWords(source, 0).first { it.text == secret }
        val area = Area(word.left, word.top, word.right, word.bottom).grown(2f)
        val out = save(source, EditState(listOf(
            Mark(1, 0, MarkKind.REDACT, area, 0), Mark(2, 0, MarkKind.REDACT, Area(38f, 178f, 242f, 202f), 0)
        )))

        assertFalse(everything(out).contains(secret))
        assertTrue(PdfEngine.shownWords(out, 0).isEmpty())
        assertEquals("other page", PdfEngine.shownWords(out, 1).joinToString(" ") { it.text })
        PDDocument.load(out).use { document ->
            val pictures = document.document.objects.map { it.`object` }.filterIsInstance<COSStream>()
                .filter { it.getDictionaryObject(COSName.SUBTYPE) == COSName.IMAGE }
            assertEquals("Only the painted-over page is left", 1, pictures.size)
            assertTrue(document.getPage(1).resources.xObjectNames.toList().isEmpty())
            assertEquals(2, document.numberOfPages)
        }
        val image = look(out)
        assertColor(Color.BLACK, image, area.centerX.toInt(), area.centerY.toInt())
        assertColor(Color.CYAN, image, 50, 290)
    }

    @Test fun privateDetailsAreSuggestedFromTheText() {
        val source = file("private.pdf")
        PDDocument().use { document ->
            val page = PDPage(PDRectangle(500f, 400f))
            document.addPage(page)
            PDPageContentStream(document, page).use {
                it.write("Call +880 1711-123456 today", 40f, 300f)
                it.write("Mail rahim@example.com on 2026-12-25", 40f, 250f)
            }
            document.save(source)
        }
        val hits = PrivateInfo.find(0, PdfEngine.shownWords(source, 0))
        assertEquals(listOf("+880 1711-123456", "rahim@example.com"), hits.map { it.text })
    }
}
