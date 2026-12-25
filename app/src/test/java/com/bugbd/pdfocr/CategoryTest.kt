package com.bugbd.pdfocr

import com.bugbd.pdfocr.ui.Category
import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryTest {
    @Test fun documentsAreSortedByExtension() {
        assertEquals(Category.PDF, Category.of("Scan.PDF"))
        assertEquals(Category.IMAGE, Category.of("IMG_1.jpeg"))
        assertEquals(Category.IMAGE, Category.of("a.b.PNG"))
        assertEquals(Category.TEXT, Category.of("notes.txt"))
        assertEquals(Category.PDF, Category.of("no-extension"))
    }
}
