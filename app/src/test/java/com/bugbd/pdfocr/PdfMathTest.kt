package com.bugbd.pdfocr

import com.bugbd.pdfocr.pdf.Crop
import com.bugbd.pdfocr.pdf.Orientation
import com.bugbd.pdfocr.pdf.PaperSize
import com.bugbd.pdfocr.pdf.PdfMath
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfMathTest {
    @Test fun cropFollowsTheShownPage() {
        val crop = Crop(0.1f, 0.2f, 0.3f, 0.4f)
        assertEquals(crop, crop.unrotated(0))
        assertEquals(Crop(0.2f, 0.3f, 0.4f, 0.1f), crop.unrotated(90))
        assertEquals(Crop(0.3f, 0.4f, 0.1f, 0.2f), crop.unrotated(180))
        assertEquals(Crop(0.4f, 0.1f, 0.2f, 0.3f), crop.unrotated(-90))
    }

    @Test fun picturesFitThePage() {
        val wide = PdfMath.place(2000, 1000, PaperSize.A4, Orientation.AUTO, 20f)
        assertEquals(842f, wide.pageWidth)
        assertEquals(802f, wide.width, 0.01f)
        assertEquals(401f, wide.height, 0.01f)
        assertEquals(595f, PdfMath.place(2000, 1000, PaperSize.A4, Orientation.PORTRAIT, 0f).pageWidth)
        assertEquals(1190f, PdfMath.place(100, 200, PaperSize.IMAGE, Orientation.AUTO, 0f).pageHeight, 0.01f)
    }

    @Test fun findsAndGroups() {
        assertEquals(listOf(0 until 2, 3 until 5), PdfMath.matches("Ab abz", "AB"))
        assertEquals(emptyList<IntRange>(), PdfMath.matches("abc", " "))
        assertEquals(listOf(0 until 2, 2 until 4, 4 until 5), PdfMath.groups(5, 2))
    }
}
