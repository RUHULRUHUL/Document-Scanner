package com.bugbd.pdfocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.editor.FULL_PAGE
import com.bugbd.pdfocr.editor.renderPage
import com.bugbd.pdfocr.smart.CardSize
import com.bugbd.pdfocr.smart.SmartMode
import com.bugbd.pdfocr.smart.SmartScan
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Each mode on a drawn picture of a light page on a dark desk. Removes the drafts it makes. */
@RunWith(AndroidJUnit4::class)
class SmartScanTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @After fun removePictures() {
        context.cacheDir.listFiles { file -> file.name.startsWith("smart-") }?.forEach { it.delete() }
    }

    private fun photo(name: String, width: Int, height: Int) = File(context.cacheDir, "smart-$name.jpg").apply {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(40, 40, 40))
        canvas.drawRect(width * 0.1f, height * 0.15f, width * 0.9f, height * 0.85f, Paint().apply { color = Color.rgb(225, 225, 225) })
        outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
    }.toUri()

    @Test fun documentModesCutToThePage() {
        for (mode in listOf(SmartMode.CAMERA, SmartMode.RECEIPT, SmartMode.WHITEBOARD)) {
            val project = SmartScan.build(context, mode, listOf(photo(mode.name, 1200, 1600)))
            val page = project.pages.single()
            assertNotEquals(FULL_PAGE, page.crop)
            assertEquals(mode.filter, page.filter)
            val result = renderPage(project.original(page), page, 1000)
            assert(Color.red(result.getPixel(3, 3)) > 180) { "desk left in the corner" }
            project.delete()
        }
    }

    @Test fun identityCardGoesOnOneSheetAtItsRealSize() {
        val project = SmartScan.build(
            context, SmartMode.ID_CARD, listOf(photo("front", 1600, 1200), photo("back", 1600, 1200)), CardSize.BANK_CARD
        )
        // The sides stay apart until they have been edited.
        assertEquals(2, project.pages.size)
        assertEquals(CardSize.BANK_CARD, SmartScan.pendingCard(project))
        SmartScan.joinCard(project)
        assertEquals(null, SmartScan.pendingCard(project))
        val page = project.pages.single()
        val sheet = renderPage(project.original(page), page, 2339)
        assertEquals(1654 to 2339, sheet.width to sheet.height)
        // The paper around the cards stays white and both cards are drawn.
        assertEquals(255, Color.red(sheet.getPixel(10, 10)))
        val inked = (0 until sheet.height).count { Color.red(sheet.getPixel(sheet.width / 2, it)) < 250 }
        assertEquals(2 * 54 * 1654 / 210f, inked.toFloat(), 40f)
        project.delete()
    }

    @Test fun sidewaysCameraShotOfABookIsTurnedBeforeItIsSplit() {
        // As the camera saves it: upright, with the left page in the upper half.
        val shot = File(context.cacheDir, "smart-sideways.jpg")
        val bitmap = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(40, 40, 40))
            drawRect(120f, 160f, 1080f, 800f, Paint().apply { color = Color.rgb(240, 240, 240) })
            drawRect(120f, 800f, 1080f, 1440f, Paint().apply { color = Color.rgb(190, 190, 190) })
        }
        shot.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()

        val two = SmartScan.build(context, SmartMode.BOOK, listOf(shot.toUri()))
        val shades = two.pages.map {
            val page = renderPage(two.original(it), it.copy(filter = com.bugbd.pdfocr.editor.Filter.ORIGINAL), 800)
            Color.red(page.getPixel(page.width / 2, page.height / 2))
        }
        assertEquals(2, shades.size)
        assertEquals(240f, shades[0].toFloat(), 12f)
        assertEquals(190f, shades[1].toFloat(), 12f)
        two.delete()

        val one = SmartScan.build(context, SmartMode.BOOK, listOf(shot.toUri()), twoPages = false)
        assertEquals(1, one.pages.size)
        one.delete()
    }

    @Test fun bookBecomesTwoPagesAndCollageBecomesOne() {
        val book = SmartScan.build(context, SmartMode.BOOK, listOf(photo("book", 1600, 1200)))
        assertEquals(2, book.pages.size)
        val widths = book.pages.map { renderPage(book.original(it), it, 800).width }
        assertEquals(widths[0].toFloat(), widths[1].toFloat(), 8f)
        book.delete()
        val collage = SmartScan.build(context, SmartMode.COLLAGE, (1..3).map { photo("collage$it", 800, 600) })
        assertEquals(1, collage.pages.size)
        collage.delete()
    }
}
