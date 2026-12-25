package com.bugbd.pdfocr

import com.bugbd.pdfocr.importer.FileKind
import com.bugbd.pdfocr.importer.Imports
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportRulesTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test fun knowsFilesByTheirFirstBytes() {
        assertEquals(FileKind.PDF, FileKind.of("%PDF-1.7".toByteArray()))
        assertEquals(FileKind.JPEG, FileKind.of(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals(FileKind.PNG, FileKind.of(bytes(0x89, 0x50, 0x4E, 0x47)))
        assertEquals(FileKind.WEBP, FileKind.of("RIFF0000WEBP".toByteArray()))
        assertNull(FileKind.of("RIFF0000WAVE".toByteArray()))
        assertNull(FileKind.of(ByteArray(0)))
    }

    @Test fun namesCannotLeaveTheFolder() {
        assertEquals("passwd.pdf", Imports.safeName("../../etc/passwd", FileKind.PDF))
        assertEquals("evil.png", Imports.safeName("..\\..\\evil.exe", FileKind.PNG))
        assertEquals("Import_5.jpg", Imports.safeName("..", FileKind.JPEG, now = 5))
        assertEquals("বিল.pdf", Imports.safeName("বিল.PDF", FileKind.PDF))
    }
}
