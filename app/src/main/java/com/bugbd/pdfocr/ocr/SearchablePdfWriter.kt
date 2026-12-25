package com.bugbd.pdfocr.ocr

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.DeflaterOutputStream

/**
 * Writes a PDF whose pages show a JPEG image with invisible text over it, so it can be searched and
 * copied. Android's PdfDocument is not used because it stores shaped glyphs, which breaks the text of
 * scripts such as Bangla and Hindi; here the exact Unicode is stored. Pages go straight to [output],
 * so memory use does not grow with the page count.
 */
class SearchablePdfWriter(private val output: OutputStream) {

    private var written = 0L
    private val offsets = sortedMapOf<Int, Long>()
    private val pageIds = mutableListOf<Int>()
    private var nextId = FIRST_PAGE_OBJECT

    init {
        emit("%PDF-1.5\n%\u00e2\u00e3\u00cf\u00d3\n")
        writeFont()
    }

    /** [widthPt] x [heightPt] is the page size in points; [lines] are in image pixels. */
    fun addPage(jpeg: ByteArray, imageWidth: Int, imageHeight: Int, widthPt: Int, heightPt: Int, lines: List<OcrLine>) {
        val pageId = nextId++
        val contentId = nextId++
        val imageId = nextId++
        pageIds += pageId
        obj(
            pageId,
            "<< /Type /Page /Parent $PAGES 0 R /MediaBox [0 0 $widthPt $heightPt] /Contents $contentId 0 R " +
                "/Resources << /Font << /F1 $FONT 0 R >> /XObject << /Im $imageId 0 R >> >> >>"
        )
        stream(contentId, "/Filter /FlateDecode", deflate(content(imageWidth, imageHeight, widthPt, heightPt, lines)))
        stream(
            imageId,
            "/Type /XObject /Subtype /Image /Width $imageWidth /Height $imageHeight " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode",
            jpeg
        )
    }

    /** Completes the document. The caller closes [output]. */
    fun finish() {
        obj(PAGES, "<< /Type /Pages /Count ${pageIds.size} /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] >>")
        obj(CATALOG, "<< /Type /Catalog /Pages $PAGES 0 R >>")
        val xref = written
        emit("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.values.forEach { emit(String.format(Locale.ROOT, "%010d 00000 n \n", it)) }
        emit("trailer\n<< /Size ${offsets.size + 1} /Root $CATALOG 0 R >>\nstartxref\n$xref\n%%EOF\n")
        output.flush()
    }

    private fun content(imageWidth: Int, imageHeight: Int, widthPt: Int, heightPt: Int, lines: List<OcrLine>): ByteArray {
        val sx = widthPt.toFloat() / imageWidth
        val sy = heightPt.toFloat() / imageHeight
        val out = StringBuilder("q $widthPt 0 0 $heightPt 0 0 cm /Im Do Q\n")
        for (line in lines) {
            val text = line.text.trim()
            if (text.isEmpty() || line.width <= 0 || line.height <= 0) continue
            val size = line.height * sy * 0.8f
            // Every character is half an em wide; stretch so the line spans its box.
            val stretch = line.width * sx / (text.length * size * 0.5f) * 100f
            val x = line.left * sx
            val y = heightPt - (line.bottom - line.height * 0.2f) * sy
            out.append("BT 3 Tr /F1 ${num(size)} Tf ${num(stretch)} Tz 1 0 0 1 ${num(x)} ${num(y)} Tm <")
            text.forEach { out.append(String.format(Locale.ROOT, "%04X", it.code)) }
            out.append("> Tj ET\n")
        }
        return out.toString().toByteArray(Charsets.US_ASCII)
    }

    /** A font that is never painted: character codes are UTF-16 and map to themselves. */
    private fun writeFont() {
        obj(FONT, "<< /Type /Font /Subtype /Type0 /BaseFont /OcrText /Encoding /Identity-H /DescendantFonts [$CID_FONT 0 R] /ToUnicode $TO_UNICODE 0 R >>")
        obj(CID_FONT, "<< /Type /Font /Subtype /CIDFontType2 /BaseFont /OcrText /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> /FontDescriptor $DESCRIPTOR 0 R /DW 500 >>")
        obj(DESCRIPTOR, "<< /Type /FontDescriptor /FontName /OcrText /Flags 4 /FontBBox [0 -200 500 800] /ItalicAngle 0 /Ascent 800 /Descent -200 /CapHeight 800 /StemV 80 >>")
        val map = StringBuilder(
            "/CIDInit /ProcSet findresource begin 12 dict begin begincmap\n" +
                "/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n" +
                "/CMapName /Adobe-Identity-UCS def /CMapType 2 def\n" +
                "1 begincodespacerange <0000> <FFFF> endcodespacerange\n"
        )
        (0..255).chunked(100).forEach { chunk ->
            map.append("${chunk.size} beginbfrange\n")
            chunk.forEach { map.append(String.format(Locale.ROOT, "<%02X00> <%02XFF> <%02X00>\n", it, it, it)) }
            map.append("endbfrange\n")
        }
        map.append("endcmap CMapName currentdict /CMap defineresource pop end end\n")
        stream(TO_UNICODE, "/Filter /FlateDecode", deflate(map.toString().toByteArray(Charsets.US_ASCII)))
    }

    private fun obj(id: Int, body: String) {
        offsets[id] = written
        emit("$id 0 obj\n$body\nendobj\n")
    }

    private fun stream(id: Int, dictionary: String, data: ByteArray) {
        offsets[id] = written
        emit("$id 0 obj\n<< $dictionary /Length ${data.size} >>\nstream\n")
        output.write(data)
        written += data.size
        emit("\nendstream\nendobj\n")
    }

    private fun emit(text: String) {
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        output.write(bytes)
        written += bytes.size
    }

    private fun deflate(data: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        DeflaterOutputStream(bytes).use { it.write(data) }
        return bytes.toByteArray()
    }

    private fun num(value: Float) = String.format(Locale.ROOT, "%.2f", value)

    private companion object {
        const val CATALOG = 1
        const val PAGES = 2
        const val FONT = 3
        const val CID_FONT = 4
        const val DESCRIPTOR = 5
        const val TO_UNICODE = 6
        const val FIRST_PAGE_OBJECT = 7
    }
}
