package com.bugbd.pdfocr

import com.bugbd.pdfocr.library.LibraryRules
import com.bugbd.pdfocr.settings.AppSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRulesTest {
    private val day = 24L * 60 * 60 * 1000

    @Test fun trashKeepsForTheChosenDays() {
        val now = 100 * day
        assertFalse(LibraryRules.expired(now - 7 * day, now, 7))
        assertTrue(LibraryRules.expired(now - 7 * day - 1, now, 7))
        // Not in the Trash, or a Trash that is never emptied by itself.
        assertFalse(LibraryRules.expired(0, now, 7))
        assertFalse(LibraryRules.expired(1, now, 0))
    }

    @Test fun scanNamesAreAllowedAsFileNames() {
        val name = AppSettings.scanName("Bill", 0, "pdf")
        assertTrue(name, name.matches(Regex("""Bill \d{4}-\d{2}-\d{2} \d{2}\.\d{2}\.pdf""")))
    }
}
