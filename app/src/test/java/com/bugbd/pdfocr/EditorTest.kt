package com.bugbd.pdfocr

import com.bugbd.pdfocr.editor.FULL_PAGE
import com.bugbd.pdfocr.editor.Filter
import com.bugbd.pdfocr.editor.Filters
import com.bugbd.pdfocr.editor.PageEdit
import com.bugbd.pdfocr.editor.isConvex
import com.bugbd.pdfocr.editor.rotatePoint
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorTest {
    private fun gray(level: Int) = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
    private fun level(pixel: Int) = pixel and 0xFF

    @Test fun pageEditsSurviveBeingWrittenDown() {
        val edit = PageEdit("a.jpg", listOf(0.1f, 0f, 0.9f, 0f, 1f, 1f, 0f, 1f), 270, Filter.BW, 40, -5, 10, 20, 30)
        assertEquals(edit, PageEdit.decode(edit.encode()))
        assertNull(PageEdit.decode("damaged"))
    }

    @Test fun turningBackRestoresAPoint() {
        for (rotation in listOf(0, 90, 180, 270)) {
            val (x, y) = rotatePoint(0.25f, 0.75f, rotation)
            val (backX, backY) = rotatePoint(x, y, 360 - rotation)
            assertEquals(0.25f, backX, 0.0001f)
            assertEquals(0.75f, backY, 0.0001f)
        }
    }

    @Test fun crossedCornersAreRefused() {
        assertTrue(isConvex(FULL_PAGE))
        assertFalse(isConvex(listOf(0f, 0f, 1f, 1f, 1f, 0f, 0f, 1f)))
        assertFalse(isConvex(listOf(0f, 0f, 1f, 0f, 0.1f, 0.1f, 0f, 1f)))
    }

    @Test fun noChangeLeavesPixelsAlone() {
        val pixels = IntArray(64) { gray(it * 4) }
        val before = pixels.copyOf()
        Filters.apply(pixels, 8, 8, PageEdit("a", filter = Filter.BW, strength = 0))
        assertArrayEquals(before, pixels)
    }

    @Test fun blackAndWhiteKeepsTextInAShadow() {
        // Paper that darkens from left to right, with a darker stroke on each half.
        val width = 100
        val pixels = IntArray(width * 40) {
            val x = it % width
            val paper = 240 - x
            gray(if ((x == 20 || x == 80) && it / width in 10..30) paper / 3 else paper)
        }
        Filters.apply(pixels, width, 40, PageEdit("a", filter = Filter.BW))
        assertEquals(0, level(pixels[20 * width + 20]))
        assertEquals(0, level(pixels[20 * width + 80]))
        assertEquals(255, level(pixels[20 * width + 50]))
        assertEquals(255, level(pixels[20 * width + 95]))
    }

    @Test fun brightnessContrastAndStrengthDoWhatTheySay() {
        fun after(edit: PageEdit) = IntArray(9) { gray(100) }.also { Filters.apply(it, 3, 3, edit) }.let { level(it[4]) }
        assertTrue(after(PageEdit("a", brightness = 50)) > 100)
        assertTrue(after(PageEdit("a", contrast = 50)) < 100)
        val full = after(PageEdit("a", filter = Filter.LIGHTEN))
        val half = after(PageEdit("a", filter = Filter.LIGHTEN, strength = 50))
        assertTrue(100 < half && half < full)
    }

    @Test fun noiseReductionRemovesASpeck() {
        val pixels = IntArray(25) { gray(if (it == 12) 0 else 200) }
        Filters.apply(pixels, 5, 5, PageEdit("a", noise = 100))
        assertEquals(200, level(pixels[12]))
    }
}
