package com.bugbd.pdfocr

import com.bugbd.pdfocr.library.LibraryRules
import com.bugbd.pdfocr.share.BarcodeKind
import com.bugbd.pdfocr.share.CodeImage
import com.bugbd.pdfocr.share.CodeKind
import com.bugbd.pdfocr.share.Codes
import com.bugbd.pdfocr.share.Sheets
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodesTest {
    /** Draws the code four times larger and reads it back, as a scanner would. */
    private fun read(content: String, format: BarcodeFormat): String {
        val matrix = CodeImage.matrix(content, format)!!
        val rows = if (matrix.height == 1) 40 else matrix.height
        val width = matrix.width * 4
        val pixels = IntArray(width * rows * 4) { i ->
            if (matrix[i % width / 4, if (matrix.height == 1) 0 else i / width / 4]) 0 else 0xFFFFFF
        }
        val image = BinaryBitmap(GlobalHistogramBinarizer(RGBLuminanceSource(width, rows * 4, pixels)))
        return MultiFormatReader().decode(image, mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(format))).text
    }

    @Test fun everyQrContentReadsBackAsWritten() {
        val wifi = Codes.wifi("My;Home: \"5G\"", "p,a\\ss;1", "WPA")
        val card = Codes.contact("রহিম, উদ্দিন", "+8801711123456", "rahim@example.com", "A;B Ltd")
        val mail = Codes.email("a@b.com", "Hello & welcome", "1+1=2\nবাংলা")
        listOf("সাদা কাগজ", "مرحبا", Codes.link("example.com/a?b=1"), wifi, card, mail, Codes.phone("+88017")).forEach {
            assertEquals(it, read(it, BarcodeFormat.QR_CODE))
        }
        Codes.parse(wifi).let {
            assertEquals(CodeKind.WIFI, it.kind)
            assertEquals(listOf("My;Home: \"5G\"", "p,a\\ss;1", "WPA"), listOf(it.network, it.password, it.security))
            assertTrue("p,a" !in it.summary)
        }
        Codes.parse(card).let {
            assertEquals(listOf("রহিম, উদ্দিন", "+8801711123456", "rahim@example.com", "A;B Ltd"),
                listOf(it.name, it.phone, it.email, it.organization))
        }
        Codes.parse(mail).let {
            assertEquals(listOf("a@b.com", "Hello & welcome", "1+1=2\nবাংলা"), listOf(it.email, it.subject, it.body))
        }
        assertEquals("+88017", Codes.parse(Codes.phone("+88017")).phone)
    }

    @Test fun codesFromOtherAppsAreUnderstood() {
        assertEquals("Sean Owen", Codes.parse("MECARD:N:Owen,Sean;TEL:123;;").name)
        assertEquals("Ada Byron", Codes.parse("BEGIN:VCARD\r\nN:Byron;Ada;;;\r\nitem1.TEL;TYPE=CELL:99\r\nEND:VCARD").name)
        assertEquals("99", Codes.parse("BEGIN:VCARD\r\nN:Byron;Ada\r\nitem1.TEL;TYPE=CELL:99\r\nEND:VCARD").phone)
        assertEquals("hi: you", Codes.parse("SMSTO:017:hi: you").body)
        assertEquals(CodeKind.PRODUCT, Codes.parse("4006381333931", product = true).kind)
        // Never offered as a link to open.
        assertEquals(CodeKind.TEXT, Codes.parse("javascript:alert(1)").kind)
        assertEquals(CodeKind.TEXT, Codes.parse("intent://x#Intent;end").kind)
    }

    @Test fun linksGetASchemeOnlyWhenMissing() {
        assertEquals("https://example.com", Codes.link(" example.com "))
        assertEquals("http://example.com", Codes.link("http://example.com"))
        assertEquals("https://example.com:8080/a", Codes.link("example.com:8080/a"))
    }

    @Test fun olderHistoryStillOpens() {
        assertEquals("https://a.b/c, d", Codes.fromHistory("URL: https://a.b/c, d, Title: "))
        assertEquals("hello", Codes.fromHistory("Text: hello"))
        assertEquals("pass", Codes.parse(Codes.fromHistory("Wi-Fi SSID: home, Password: pass, Encryption: 2")).password)
        assertEquals("Scanned PDF document", Codes.fromHistory("Scanned PDF document"))
    }

    @Test fun barcodesFollowTheirRulesAndReadBack() {
        assertEquals("4006381333931", BarcodeKind.EAN_13.accept("400638133393"))
        assertEquals("4006381333931", BarcodeKind.EAN_13.accept("4006381333931"))
        assertNull(BarcodeKind.EAN_13.accept("4006381333932"))
        assertEquals("036000291452", BarcodeKind.UPC_A.accept("03600029145"))
        assertEquals("73513537", BarcodeKind.EAN_8.accept("7351353"))
        assertNull(BarcodeKind.ITF.accept("123"))
        assertNull(BarcodeKind.CODE_128.accept("বাংলা"))
        assertNull(BarcodeKind.EAN_13.accept("৪০০৬৩৮১৩৩৩৯৩"))
        assertEquals("AB-12", BarcodeKind.CODE_39.accept("ab-12"))
        val samples = mapOf(
            BarcodeKind.CODE_128 to "Box 42/a", BarcodeKind.EAN_13 to "4006381333931", BarcodeKind.EAN_8 to "73513537",
            BarcodeKind.UPC_A to "036000291452", BarcodeKind.CODE_39 to "AB-12", BarcodeKind.ITF to "12345678901234"
        )
        assertEquals(BarcodeKind.entries.toSet(), samples.keys)
        samples.forEach { (kind, text) -> assertEquals(text, read(kind.accept(text)!!, kind.format)) }
    }

    @Test fun tooMuchTextIsRefusedNotCrashed() = assertNull(CodeImage.matrix("x".repeat(5000), BarcodeFormat.QR_CODE))

    @Test fun pagesAreLaidOutAsLargeAsPossible() {
        val a4 = 595f / 842f
        assertEquals(1 to 2, Sheets.grid(2, 595f, 842f, 1 / a4))
        assertEquals(2 to 1, Sheets.grid(2, 842f, 595f, a4))
        assertEquals(2 to 2, Sheets.grid(4, 595f, 842f, a4))
        assertEquals(3 to 2, Sheets.grid(6, 842f, 595f, a4))
        assertEquals(3 to 3, Sheets.grid(9, 595f, 842f, a4))
        assertEquals(listOf(1, 1, 2, 3), listOf(1, 4, 5, 9).map { Sheets.count(it, 4) })
        val last = Sheets.cell(8, 3, 3, 595f, 842f)
        assertEquals(595f - 18, last.left + last.width, 0.01f)
        assertEquals(842f - 18, last.top + last.height, 0.01f)
    }

    @Test fun manyNamesSortInOrder() {
        assertEquals(listOf("Bill 1", "Bill 2"), LibraryRules.numbered(" Bill ", 2))
        val names = LibraryRules.numbered("Bill", 12)
        assertEquals("Bill 01", names.first())
        assertEquals(names, names.sorted())
    }
}
