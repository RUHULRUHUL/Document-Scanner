package com.bugbd.pdfocr

import com.bugbd.pdfocr.ocr.Receipt
import com.bugbd.pdfocr.ocr.Translator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextToolsTest {
    @Test fun readsAnEnglishReceipt() {
        val receipt = Receipt.parse(
            "CASH MEMO\nRahim General Store\nDate: 12/03/2026\nTotal items: 3\nSubtotal 1,100.00\nGrand Total: 1,250.50\nThank you"
        )
        assertEquals(Receipt("Rahim General Store", "12/03/2026", "1,250.50"), receipt)
    }

    @Test fun readsBanglaDigitsAndATotalOnTheNextLine() {
        val receipt = Receipt.parse("করিম স্টোর\n৫ মার্চ\n২০২৬-০৩-০৫\nমোট\n১২৫০ টাকা")
        assertEquals(Receipt("করিম স্টোর", "2026-03-05", "1250"), receipt)
    }

    @Test fun doesNotInventWhatIsMissing() {
        val receipt = Receipt.parse("Hello there\nNothing to pay")
        assertNull(receipt.date)
        assertNull(receipt.total)
    }

    @Test fun suggestsTheLanguageFromTheScript() {
        assertEquals("bn", Translator.guess("আমার সোনার বাংলা Invoice"))
        assertEquals("hi", Translator.guess("भारत महान देश"))
        assertEquals("ja", Translator.guess("これは日本語です"))
        assertEquals("en", Translator.guess("12345"))
    }
}
