package com.bugbd.pdfocr

import com.bugbd.pdfocr.convert.Block
import com.bugbd.pdfocr.convert.Box
import com.bugbd.pdfocr.convert.Layout
import com.bugbd.pdfocr.convert.Ooxml
import com.bugbd.pdfocr.convert.SlidePicture
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class ConvertTest {
    /** Kept after the run, so the files can also be opened by other programs. */
    private val folder = File("build/convert-samples").apply { mkdirs() }

    private fun word(text: String, x: Float, y: Float) = Box(text, x, y, x + text.length * 6f, y + 10f)

    @Test fun wordsBecomeParagraphs() {
        val words = listOf(word("world", 40f, 1f), word("Hello", 0f, 0f), word("again", 0f, 13f), word("Next", 0f, 60f))
        assertEquals(listOf("Hello world again", "Next"), Layout.paragraphs(words))
        assertEquals(emptyList<String>(), Layout.paragraphs(emptyList()))
    }

    @Test fun wordsBecomeATable() {
        val words = listOf(
            word("Price", 10f, 0f), word("list", 44f, 0f),
            word("Item", 0f, 20f), word("Qty", 100f, 20f), word("Total", 200f, 20f),
            word("Blue", 0f, 40f), word("pen", 28f, 40f), word("2", 102f, 40f), word("1,200", 201f, 40f),
            word("Ink", 0f, 60f), word("75", 205f, 60f)
        )
        assertEquals(
            listOf(
                listOf("Price list", "", ""), listOf("Item", "Qty", "Total"),
                listOf("Blue pen", "2", "1,200"), listOf("Ink", "", "75")
            ),
            Layout.table(words)
        )
    }

    @Test fun wordFilesKeepTheirText() {
        val file = File(folder, "sample.docx")
        Ooxml.writeDocx(file, listOf(listOf("First <para> & \u0007more", "বাংলা লেখা"), listOf("Page two")))
        val blocks = Ooxml.readDocx(file)
        assertEquals(1, blocks.count { it == Block.PageBreak })
        val texts = blocks.filterIsInstance<Block.Text>().map { it.text }
        assertEquals(listOf("First <para> & more", "বাংলা লেখা", "Page two"), texts)
    }

    @Test fun excelFilesKeepNumbersAndCodes() {
        val file = File(folder, "sample.xlsx")
        Ooxml.writeXlsx(file, listOf(listOf(listOf("Code", "Total"), listOf("007", "1,200.50")), listOf(listOf("x", "", "y"))))
        val sheets = Ooxml.readXlsx(file)
        assertEquals(listOf(listOf("Code", "Total"), listOf("007", "1200.50")), sheets[0].rows)
        assertEquals(listOf(listOf("x", "", "y")), sheets[1].rows)
        assertEquals("AB", Ooxml.column(27))
    }

    @Test fun slidesAreWritten() {
        val jpeg = javaClass.classLoader!!.getResourceAsStream("pixel.jpg")!!.readBytes()
        val file = File(folder, "sample.pptx")
        Ooxml.writePptx(file, listOf(SlidePicture(jpeg, 600, 800), SlidePicture(jpeg, 800, 600)))
        assertEquals(2, Ooxml.readPptx(file).size)
    }
}
