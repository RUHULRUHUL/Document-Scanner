package com.bugbd.pdfocr

import com.bugbd.pdfocr.editor.Filter
import com.bugbd.pdfocr.editor.Filters
import com.bugbd.pdfocr.editor.PageEdit
import org.junit.Assert.assertTrue
import org.junit.Test

class MagicColorTest {
    private val width = 400
    private val height = 560
    private val navy = rgb(50, 66, 84)
    private val orange = rgb(200, 130, 52)

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun channels(p: Int) = listOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF)
    private fun light(p: Int) = channels(p).sum() / 3

    private fun shaded(p: Int, light: Float) = channels(p).map { (it * light).toInt() }.let { (r, g, b) -> rgb(r, g, b) }

    private fun magic(light: (x: Int, y: Int) -> Float = { _, _ -> 1f }, page: (x: Int, y: Int) -> Int): (Int, Int) -> Int {
        val pixels = IntArray(width * height) { shaded(page(it % width, it / width), light(it % width, it / width)) }
        Filters.apply(pixels, width, height, PageEdit("a", filter = Filter.MAGIC))
        return { x, y -> pixels[y * width + x] }
    }

    private fun spread(values: List<Int>) = (0..2).maxOf { c -> values.maxOf { channels(it)[c] } - values.minOf { channels(it)[c] } }

    private val paper = rgb(215, 208, 196)

    @Test fun aSolidDarkHeaderStaysDarkAndEven() {
        // White title letters over part of the header are what made the patches uneven.
        val after = magic { x, y ->
            if (y >= 90) paper else if (y in 35..50 && x in 40..200 && x % 12 < 5) paper else navy
        }
        val header = (4 until width step 7).flatMap { x -> listOf(6, 20, 65, 80).map { y -> after(x, y) } }
        assertTrue("uneven by ${spread(header)}", spread(header) <= 25)
        assertTrue("too light", header.all { light(it) < 110 })
        assertTrue("paper not white", light(after(200, 400)) > 230)
    }

    @Test fun aBlurredEdgeDoesNotLetLightIntoABlackHeader() {
        val after = magic { x, y ->
            val level = (45 + (y - 88) * 14).coerceIn(45, 210)
            if (y in 35..50 && x in 40..200 && x % 12 < 5) paper else rgb(level, level, level)
        }
        val header = (4 until width step 7).flatMap { x -> listOf(6, 20, 65, 80).map { y -> after(x, y) } }
        assertTrue("uneven by ${spread(header)}", spread(header) <= 25)
        assertTrue("too light", header.all { light(it) < 80 })
    }

    @Test fun aColouredBarIsOneColour() {
        val after = magic { x, y -> if (x in 100..220 && y in 200..420) orange else paper }
        val bar = (103..217 step 6).flatMap { x -> (203..417 step 9).map { y -> after(x, y) } }
        assertTrue("uneven by ${spread(bar)}", spread(bar) <= 25)
    }

    @Test fun aGradualShadowIsStillRemoved() {
        // Falls to a third of the light, as in the fold of a book.
        val after = magic({ x, _ -> 1f - 0.67f * x / width }) { x, y -> if (y % 20 < 3 && x % 9 < 4) rgb(30, 30, 30) else paper }
        for (x in 5 until width - 30 step 10) assertTrue("grey at $x: ${light(after(x, 311))}", light(after(x, 311)) > 200)
    }

    @Test fun aHardShadowIsStillRemoved() {
        val after = magic({ x, _ -> if (x < 200) 1f else 0.55f }) { _, _ -> paper }
        for (x in listOf(20, 150, 250, 380)) assertTrue("grey at $x", light(after(x, 300)) > 220)
    }
}
