package com.bugbd.pdfocr.convert

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/** A picture that fills one slide. */
class SlidePicture(val jpeg: ByteArray, val width: Int, val height: Int)

sealed interface Block {
    data class Text(val text: String, val heading: Boolean = false) : Block
    data class Table(val rows: List<List<String>>) : Block
    data object PageBreak : Block
}

data class Sheet(val name: String, val rows: List<List<String>>)

/**
 * Word, Excel and PowerPoint files are zipped XML. Only the small part needed here is written and
 * read, which avoids a very large library.
 */
object Ooxml {
    private const val XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
    private const val RELATIONS = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val TYPE = "application/vnd.openxmlformats-officedocument"

    fun escape(text: String): String = buildString {
        for (c in text) when {
            c == '&' -> append("&amp;")
            c == '<' -> append("&lt;")
            c == '>' -> append("&gt;")
            c == '"' -> append("&quot;")
            // Control characters are not allowed in XML at all.
            c < ' ' && c != '\t' && c != '\n' -> Unit
            c == '\uFFFE' || c == '\uFFFF' -> Unit
            else -> append(c)
        }
    }

    private fun zip(out: File, parts: List<Pair<String, ByteArray>>) {
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            for ((name, bytes) in parts) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    private fun part(name: String, body: String) = name to (XML + body).toByteArray()

    private fun types(overrides: List<Pair<String, String>>) = part(
        "[Content_Types].xml",
        """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
            """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
            """<Default Extension="xml" ContentType="application/xml"/><Default Extension="jpg" ContentType="image/jpeg"/>""" +
            overrides.joinToString("") { (path, type) -> """<Override PartName="/$path" ContentType="$TYPE.$type+xml"/>""" } +
            "</Types>"
    )

    /** [targets] are (kind of relation, path), numbered rId1 upwards in the order given. */
    private fun relations(name: String, targets: List<Pair<String, String>>) = part(
        name,
        """<Relationships xmlns="$RELATIONS">""" +
            targets.mapIndexed { i, (kind, target) ->
                """<Relationship Id="rId${i + 1}" Type="$OFFICE/$kind" Target="$target"/>"""
            }.joinToString("") + "</Relationships>"
    )

    /** One list of paragraphs for each page of the source. */
    fun writeDocx(out: File, pages: List<List<String>>) {
        val rtl = Regex("[\\u0590-\\u08FF]")
        val body = StringBuilder()
        pages.forEachIndexed { index, paragraphs ->
            if (index > 0) body.append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
            for (text in paragraphs) {
                val direction = if (rtl.containsMatchIn(text)) "<w:bidi/>" else ""
                val run = if (direction.isEmpty()) "" else "<w:rPr><w:rtl/></w:rPr>"
                body.append("""<w:p><w:pPr>$direction<w:spacing w:after="160"/></w:pPr><w:r>$run<w:t xml:space="preserve">""")
                    .append(escape(text)).append("</w:t></w:r></w:p>")
            }
        }
        zip(
            out, listOf(
                types(listOf("word/document.xml" to "wordprocessingml.document.main")),
                relations("_rels/.rels", listOf("officeDocument" to "word/document.xml")),
                part(
                    "word/document.xml",
                    """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body""" +
                        """<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134"/></w:sectPr></w:body></w:document>"""
                )
            )
        )
    }

    fun column(index: Int): String {
        var i = index
        var name = ""
        do {
            name = ('A' + i % 26) + name
            i = i / 26 - 1
        } while (i >= 0)
        return name
    }

    /** Plain numbers become numbers, so they can be added up; codes such as 007 stay as text. */
    private val NUMBER = Regex("-?(0|[1-9]\\d{0,14})(\\.\\d+)?")

    fun writeXlsx(out: File, sheets: List<List<List<String>>>) {
        val parts = mutableListOf(
            types(
                listOf("xl/workbook.xml" to "spreadsheetml.sheet.main") +
                    sheets.indices.map { "xl/worksheets/sheet${it + 1}.xml" to "spreadsheetml.worksheet" }
            ),
            relations("_rels/.rels", listOf("officeDocument" to "xl/workbook.xml")),
            relations("xl/_rels/workbook.xml.rels", sheets.indices.map { "worksheet" to "worksheets/sheet${it + 1}.xml" }),
            part(
                "xl/workbook.xml",
                """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="$OFFICE"><sheets>""" +
                    sheets.indices.joinToString("") { """<sheet name="Page ${it + 1}" sheetId="${it + 1}" r:id="rId${it + 1}"/>""" } +
                    "</sheets></workbook>"
            )
        )
        sheets.forEachIndexed { s, rows ->
            val data = StringBuilder()
            rows.forEachIndexed { r, cells ->
                data.append("""<row r="${r + 1}">""")
                cells.forEachIndexed { c, value ->
                    val at = column(c) + (r + 1)
                    val number = value.replace(",", "")
                    when {
                        value.isEmpty() -> Unit
                        NUMBER.matches(number) -> data.append("""<c r="$at"><v>$number</v></c>""")
                        else -> data.append("""<c r="$at" t="inlineStr"><is><t xml:space="preserve">${escape(value)}</t></is></c>""")
                    }
                }
                data.append("</row>")
            }
            val width = rows.maxOfOrNull { it.size } ?: 0
            val columns = if (width == 0) "" else "<cols>" + (0 until width).joinToString("") { c ->
                val longest = rows.maxOf { it.getOrElse(c) { "" }.length }
                """<col min="${c + 1}" max="${c + 1}" width="${(longest + 2).coerceIn(8, 60)}" customWidth="1"/>"""
            } + "</cols>"
            parts += part(
                "xl/worksheets/sheet${s + 1}.xml",
                """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">$columns<sheetData>$data</sheetData></worksheet>"""
            )
        }
        zip(out, parts)
    }

    private const val SLIDE_NS = """xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="$OFFICE" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main""""
    private const val TREE = """<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"""

    private fun theme(): String {
        val colors = listOf(
            "dk1" to "000000", "lt1" to "FFFFFF", "dk2" to "1F497D", "lt2" to "EEECE1", "accent1" to "4F81BD",
            "accent2" to "C0504D", "accent3" to "9BBB59", "accent4" to "8064A2", "accent5" to "4BACC6",
            "accent6" to "F79646", "hlink" to "0000FF", "folHlink" to "800080"
        ).joinToString("") { (name, value) -> """<a:$name><a:srgbClr val="$value"/></a:$name>""" }
        val font = """<a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/>"""
        val fill = """<a:solidFill><a:schemeClr val="phClr"/></a:solidFill>"""
        val line = """<a:ln w="9525">$fill</a:ln>"""
        val effect = "<a:effectStyle><a:effectLst/></a:effectStyle>"
        return """<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="Plain"><a:themeElements>""" +
            """<a:clrScheme name="Plain">$colors</a:clrScheme>""" +
            """<a:fontScheme name="Plain"><a:majorFont>$font</a:majorFont><a:minorFont>$font</a:minorFont></a:fontScheme>""" +
            """<a:fmtScheme name="Plain"><a:fillStyleLst>${fill.repeat(3)}</a:fillStyleLst><a:lnStyleLst>${line.repeat(3)}</a:lnStyleLst>""" +
            """<a:effectStyleLst>${effect.repeat(3)}</a:effectStyleLst><a:bgFillStyleLst>${fill.repeat(3)}</a:bgFillStyleLst></a:fmtScheme>""" +
            "</a:themeElements></a:theme>"
    }

    /** One slide per page. The slide takes the shape of the first page. */
    fun writePptx(out: File, slides: List<SlidePicture>) {
        require(slides.isNotEmpty())
        val width = 9_144_000L
        val height = (width * slides[0].height / slides[0].width).coerceIn(914_400L, 51_206_400L)
        val parts = mutableListOf(
            types(
                listOf(
                    "ppt/presentation.xml" to "presentationml.presentation.main",
                    "ppt/slideMasters/slideMaster1.xml" to "presentationml.slideMaster",
                    "ppt/slideLayouts/slideLayout1.xml" to "presentationml.slideLayout",
                    "ppt/theme/theme1.xml" to "theme"
                ) + slides.indices.map { "ppt/slides/slide${it + 1}.xml" to "presentationml.slide" }
            ),
            relations("_rels/.rels", listOf("officeDocument" to "ppt/presentation.xml")),
            part(
                "ppt/presentation.xml",
                """<p:presentation $SLIDE_NS><p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst><p:sldIdLst>""" +
                    slides.indices.joinToString("") { """<p:sldId id="${256 + it}" r:id="rId${it + 2}"/>""" } +
                    """</p:sldIdLst><p:sldSz cx="$width" cy="$height"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>"""
            ),
            relations(
                "ppt/_rels/presentation.xml.rels",
                listOf("slideMaster" to "slideMasters/slideMaster1.xml") +
                    slides.indices.map { "slide" to "slides/slide${it + 1}.xml" }
            ),
            part(
                "ppt/slideMasters/slideMaster1.xml",
                """<p:sldMaster $SLIDE_NS><p:cSld><p:spTree>$TREE</p:spTree></p:cSld>""" +
                    """<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>""" +
                    """<p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst></p:sldMaster>"""
            ),
            relations(
                "ppt/slideMasters/_rels/slideMaster1.xml.rels",
                listOf("slideLayout" to "../slideLayouts/slideLayout1.xml", "theme" to "../theme/theme1.xml")
            ),
            part("ppt/slideLayouts/slideLayout1.xml", """<p:sldLayout $SLIDE_NS type="blank"><p:cSld><p:spTree>$TREE</p:spTree></p:cSld></p:sldLayout>"""),
            relations("ppt/slideLayouts/_rels/slideLayout1.xml.rels", listOf("slideMaster" to "../slideMasters/slideMaster1.xml")),
            part("ppt/theme/theme1.xml", theme())
        )
        slides.forEachIndexed { i, picture ->
            val n = i + 1
            // Kept in proportion and centred.
            var w = width
            var h = width * picture.height / picture.width
            if (h > height) {
                h = height
                w = height * picture.width / picture.height
            }
            parts += part(
                "ppt/slides/slide$n.xml",
                """<p:sld $SLIDE_NS><p:cSld><p:spTree>$TREE<p:pic><p:nvPicPr><p:cNvPr id="2" name="Page $n"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr>""" +
                    """<p:blipFill><a:blip r:embed="rId2"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>""" +
                    """<p:spPr><a:xfrm><a:off x="${(width - w) / 2}" y="${(height - h) / 2}"/><a:ext cx="$w" cy="$h"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic></p:spTree></p:cSld></p:sld>"""
            )
            parts += relations(
                "ppt/slides/_rels/slide$n.xml.rels",
                listOf("slideLayout" to "../slideLayouts/slideLayout1.xml", "image" to "../media/page$n.jpg")
            )
            parts += "ppt/media/page$n.jpg" to picture.jpeg
        }
        zip(out, parts)
    }

    // ---- Reading ----

    private const val MAX_PART = 30 * 1024 * 1024

    private fun ZipFile.xml(name: String): Element? {
        val entry = getEntry(name) ?: return null
        val bytes = getInputStream(entry).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                // A small file can unpack to an enormous one.
                if (out.size() > MAX_PART) throw IOException("Too large")
            }
            out.toByteArray()
        }
        // No document type: it is never needed here and can be used to attack the reader.
        if (String(bytes, 0, minOf(bytes.size, 4096)).contains("<!DOCTYPE", true)) throw IOException("Unsupported")
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes)).documentElement
    }

    private fun Node.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun Element.all(name: String): List<Element> {
        val found = getElementsByTagNameNS("*", name)
        return (0 until found.length).map { found.item(it) as Element }
    }

    private fun Element.isPageBreak(): Boolean = (0 until attributes.length).map { attributes.item(it) }
        .any { it.localName == "type" && it.nodeValue == "page" }

    /** The text of a paragraph, with tabs and line breaks where the file has them. */
    private fun words(paragraph: Element): String = buildString {
        fun walk(node: Element) {
            when (node.localName) {
                "t" -> append(node.textContent)
                "tab" -> if ((node.parentNode as? Element)?.localName == "r") append('\t')
                // A page break is not part of the words.
                "br" -> if (!node.isPageBreak()) append('\n')
                else -> node.children().forEach(::walk)
            }
        }
        walk(paragraph)
    }

    fun readDocx(file: File): List<Block> = ZipFile(file).use { zip ->
        val body = zip.xml("word/document.xml")?.children()?.firstOrNull { it.localName == "body" }
            ?: throw IOException("Not a Word file")
        val blocks = mutableListOf<Block>()
        fun read(element: Element) {
            when (element.localName) {
                "p" -> {
                    val style = element.all("pStyle").firstOrNull()?.attributes?.let { a ->
                        (0 until a.length).map { a.item(it) }.firstOrNull { it.localName == "val" }?.nodeValue
                    }.orEmpty()
                    if (element.all("pageBreakBefore").isNotEmpty()) blocks += Block.PageBreak
                    val text = words(element)
                    val breaks = element.all("br").any { it.isPageBreak() }
                    // A paragraph that only holds the break adds no empty line of its own.
                    if (!breaks || text.isNotBlank()) {
                        blocks += Block.Text(text, style.startsWith("Heading", true) || style.equals("Title", true))
                    }
                    if (breaks) blocks += Block.PageBreak
                }

                "tbl" -> blocks += Block.Table(element.children().filter { it.localName == "tr" }.map { row ->
                    row.children().filter { it.localName == "tc" }.map { cell -> cell.all("p").joinToString("\n", transform = ::words) }
                })

                "sdt", "sdtContent" -> element.children().forEach(::read)
            }
        }
        body.children().forEach(::read)
        blocks
    }

    private fun columnOf(reference: String): Int =
        reference.takeWhile { it.isLetter() }.fold(0) { total, c -> total * 26 + (c.uppercaseChar() - 'A' + 1) } - 1

    fun readXlsx(file: File): List<Sheet> = ZipFile(file).use { zip ->
        val workbook = zip.xml("xl/workbook.xml") ?: throw IOException("Not an Excel file")
        val targets = zip.xml("xl/_rels/workbook.xml.rels")?.all("Relationship").orEmpty()
            .associate { it.getAttribute("Id") to it.getAttribute("Target").removePrefix("/xl/") }
        val shared = zip.xml("xl/sharedStrings.xml")?.all("si")?.map { item -> item.all("t").joinToString("") { it.textContent } }.orEmpty()
        workbook.all("sheet").mapNotNull { sheet ->
            val data = zip.xml("xl/" + targets[sheet.getAttributeNS(OFFICE, "id")]) ?: return@mapNotNull null
            val rows = data.all("row").take(5000).map { row ->
                val cells = mutableListOf<String>()
                for (cell in row.children().filter { it.localName == "c" }) {
                    val column = columnOf(cell.getAttribute("r")).let { if (it < 0) cells.size else it }
                    if (column > 200) continue
                    while (cells.size < column) cells.add("")
                    val value = cell.all("v").firstOrNull()?.textContent.orEmpty()
                    cells.add(
                        when (cell.getAttribute("t")) {
                            "s" -> value.toIntOrNull()?.let { shared.getOrNull(it) }.orEmpty()
                            "inlineStr" -> cell.all("t").joinToString("") { it.textContent }
                            "b" -> if (value == "1") "TRUE" else "FALSE"
                            else -> value
                        }
                    )
                }
                cells
            }
            Sheet(sheet.getAttribute("name"), rows)
        }
    }

    /** The paragraphs of each slide, in slide number order. */
    fun readPptx(file: File): List<List<String>> = ZipFile(file).use { zip ->
        val name = Regex("ppt/slides/slide(\\d+)\\.xml")
        val slides = zip.entries().asSequence().mapNotNull { name.matchEntire(it.name) }
            .sortedBy { it.groupValues[1].toInt() }.toList()
        if (slides.isEmpty()) throw IOException("Not a PowerPoint file")
        slides.map { match -> zip.xml(match.value)!!.all("p").map(::words).filter { it.isNotBlank() } }
    }

    /** Everything written in a file, for search. */
    fun text(file: File, extension: String): String = when (extension.lowercase()) {
        "docx" -> readDocx(file).joinToString("\n") { block ->
            when (block) {
                is Block.Text -> block.text
                is Block.Table -> block.rows.joinToString("\n") { it.joinToString(" ") }
                Block.PageBreak -> ""
            }
        }

        "xlsx" -> readXlsx(file).joinToString("\n") { sheet -> sheet.rows.joinToString("\n") { it.joinToString(" ") } }
        "pptx" -> readPptx(file).flatten().joinToString("\n")
        else -> ""
    }
}
