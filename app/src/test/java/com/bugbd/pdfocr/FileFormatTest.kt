package com.bugbd.pdfocr

import com.bugbd.pdfocr.helper.mimeTypeFor
import com.bugbd.pdfocr.ui.Category
import com.bugbd.pdfocr.ui.FileFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileFormatTest {
    @Test fun everySupportedExtensionHasItsOwnLabelAndType() {
        val expected = mapOf(
            "pdf" to FileFormat.PDF, "txt" to FileFormat.TXT, "doc" to FileFormat.DOC, "docx" to FileFormat.DOCX,
            "xls" to FileFormat.XLS, "xlsx" to FileFormat.XLSX, "ppt" to FileFormat.PPT, "pptx" to FileFormat.PPTX,
            "jpg" to FileFormat.JPG, "jpeg" to FileFormat.JPG, "png" to FileFormat.PNG, "webp" to FileFormat.WEBP
        )
        expected.forEach { (extension, format) ->
            assertEquals(extension, format, FileFormat.of("My file.$extension"))
            assertEquals(extension, format, FileFormat.of("MY FILE.${extension.uppercase()}"))
        }
    }

    @Test fun onlyTheLastExtensionCounts() {
        assertEquals(FileFormat.DOCX, FileFormat.of("report.pdf.docx"))
        assertEquals(FileFormat.PNG, FileFormat.of("v1.2 sketch.png"))
    }

    @Test fun theAddressIsAskedOnlyWhenTheNameDoesNotSay() {
        assertEquals(FileFormat.PDF, FileFormat.of("Old scan", "file:///data/x/scan.pdf"))
        assertEquals(FileFormat.TXT, FileFormat.of("notes.txt", "file:///data/x/notes.pdf"))
    }

    @Test fun anUnknownFileIsNotCalledAPdf() {
        assertEquals(FileFormat.UNKNOWN, FileFormat.of("archive.zip"))
        assertEquals(FileFormat.UNKNOWN, FileFormat.of("pdf", "content://media/external/file/12"))
        assertNull(Category.of("archive.zip"))
        assertEquals("*/*", mimeTypeFor("archive.zip"))
    }

    @Test fun mimeTypesMatchTheFormat() {
        assertEquals("application/msword", mimeTypeFor("a.doc"))
        assertEquals("application/vnd.ms-excel", mimeTypeFor("a.xls"))
        assertEquals("application/vnd.ms-powerpoint", mimeTypeFor("a.ppt"))
        assertEquals("image/png", mimeTypeFor("a.png"))
    }
}
