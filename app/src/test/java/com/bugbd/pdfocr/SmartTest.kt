package com.bugbd.pdfocr

import com.bugbd.pdfocr.editor.Filter
import com.bugbd.pdfocr.editor.Filters
import com.bugbd.pdfocr.editor.PageEdit
import com.bugbd.pdfocr.smart.AutoShutter
import com.bugbd.pdfocr.smart.Detect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SmartTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun gray(level: Int) = rgb(level, level, level)

    @Test fun findsALightPageOnADarkDesk() {
        val image = IntArray(100 * 120) {
            if (it % 100 in 20..79 && it / 100 in 10..99) 220 else 40
        }
        val corners = Detect.page(image, 100, 120)
        assertNotNull(corners)
        listOf(0.2f, 10 / 120f, 0.8f, 10 / 120f, 0.8f, 100 / 120f, 0.2f, 100 / 120f)
            .forEachIndexed { i, expected -> assertEquals(expected, corners!![i], 0.02f) }
    }

    @Test fun saysNothingWhenThereIsNoPage() {
        assertNull(Detect.page(IntArray(100 * 100) { 128 }, 100, 100))
        assertNull(Detect.page(IntArray(100 * 100) { if (it % 100 < 10 && it / 100 < 10) 220 else 40 }, 100, 100))
    }

    @Test fun aLitPatchOfDeskIsNotAPage() {
        val image = IntArray(100 * 100) { if (it % 100 in 20..79 && it / 100 in 20..79) 130 else 90 }
        assertNull(Detect.page(image, 100, 100))
    }

    @Test fun onePictureForEachPage() {
        val card = listOf(0.2f, 0.2f, 0.8f, 0.2f, 0.8f, 0.8f, 0.2f, 0.8f)
        val shutter = AutoShutter(steadyFrames = 5)
        fun run(frames: Int, found: List<Float>?) = (1..frames).count {
            shutter.frame(found).also { take -> if (take) shutter.captured() }
        }
        assertEquals(1, run(100, card))
        // Neither moving the card nor taking it away starts another picture.
        run(100, null)
        assertEquals(0, run(100, card))
        // Only continuing does.
        shutter.next()
        assertEquals(1, run(100, card))
    }

    @Test fun findsTheFoldOfABook() {
        val image = IntArray(100 * 50) { if (it % 100 in 44..46) 90 else 210 }
        assertEquals(0.45f, Detect.gutter(image, 100, 50), 0.02f)
        assertEquals(0.5f, Detect.gutter(IntArray(100 * 50) { 200 }, 100, 50), 0.001f)
    }

    @Test fun cleanupKeepsPrintedText() {
        val width = 60
        fun page() = IntArray(width * 60) {
            val x = it % width
            val y = it / width
            when {
                x in 10..12 && y in 10..50 -> gray(20)          // print
                x in 30..32 && y in 10..50 -> rgb(40, 60, 200)  // blue pen
                else -> gray(235)
            }
        }
        for (filter in listOf(Filter.CLEAN, Filter.NO_INK, Filter.WHITEBOARD)) {
            val pixels = page()
            Filters.apply(pixels, width, 60, PageEdit("a", filter = filter))
            assert(pixels[30 * width + 11] and 0xFF < 80) { "$filter lost the print" }
        }
        val withoutInk = page().also { Filters.apply(it, width, 60, PageEdit("a", filter = Filter.NO_INK)) }
        assertEquals(gray(255), withoutInk[30 * width + 31])
    }

    @Test fun erasingFillsWithTheSurroundingPaper() {
        val pixels = IntArray(100 * 100) { if (it % 100 in 48..52 && it / 100 in 48..52) gray(10) else gray(230) }
        Filters.erase(pixels, 100, 100, listOf(0.5f, 0.5f, 0.06f))
        assertEquals(gray(230), pixels[50 * 100 + 50])
    }

    @Test fun erasedMarksSurviveSavingAndOldListsStillOpen() {
        val edit = PageEdit("a.jpg", erase = listOf(0.1f, 0.2f, 0.03f))
        assertEquals(edit, PageEdit.decode(edit.encode()))
        val phase3 = "a.jpg|0.0,0.0,1.0,0.0,1.0,1.0,0.0,1.0|0|ORIGINAL|100|0|0|0|0"
        assertEquals(PageEdit("a.jpg"), PageEdit.decode(phase3))
    }

    @Test
    fun cardBoxKeepsTheShapeOfTheCard() {
        // A bank card and a very tall shape, in an upright 3:4 picture.
        for (card in listOf(85.6f / 54f, 54f / 85.6f, 0.3f)) {
            val c = Detect.guide(card, 0.75f)
            val width = (c[2] - c[0]) * 0.75f
            val height = c[5] - c[1]
            org.junit.Assert.assertEquals(card, width / height, 0.001f)
            org.junit.Assert.assertTrue(c.all { it in 0f..1f })
        }
    }
}
