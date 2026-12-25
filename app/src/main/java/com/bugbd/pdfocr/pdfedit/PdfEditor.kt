package com.bugbd.pdfocr.pdfedit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.bugbd.pdfocr.pdf.PageRender
import com.bugbd.pdfocr.pdf.PdfEngine
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import java.io.File
import java.io.IOException

enum class FieldKind { TEXT, TICK, CHOICE }

/** One box of a form. For ticks, [on] is the value the field has when this box is ticked. */
data class FormField(
    val name: String, val label: String, val kind: FieldKind, val page: Int, val area: Area, val value: String,
    val on: String = "", val options: List<String> = emptyList(), val multiline: Boolean = false, val maxLength: Int = -1
)

/** Writes the editor's changes into a new file. Call from a background thread. */
object PdfEditor {
    private const val OFF = "Off"

    fun fields(file: File): List<FormField> = PdfEngine.open(file).use { document ->
        val form = document.documentCatalog.acroForm ?: return emptyList()
        val pages = widgetPages(document)
        form.fieldTree.filterIsInstance<PDTerminalField>().filter { !it.isReadOnly }.flatMap { field ->
            field.widgets.mapNotNull { widget -> describe(document, field, widget, pages[widget.cosObject]) }
        }
    }

    private fun widgetPages(document: PDDocument): Map<COSDictionary, Int> = buildMap {
        document.pages.forEachIndexed { index, page -> page.annotations.forEach { put(it.cosObject, index) } }
    }

    private fun describe(document: PDDocument, field: PDTerminalField, widget: PDAnnotationWidget, page: Int?): FormField? {
        val place = widget.rectangle ?: return null
        val area = PdfEngine.shownArea(document.getPage(page ?: return null), place)
        val name = field.fullyQualifiedName ?: return null
        val label = field.alternateFieldName ?: field.partialName ?: name
        return when (field) {
            is PDTextField -> FormField(
                name, label, FieldKind.TEXT, page, area, field.value.orEmpty(),
                multiline = field.isMultiline, maxLength = field.maxLen
            )
            is PDCheckBox, is PDRadioButton -> {
                val value = field.cosObject.getDictionaryObject(COSName.V) as? COSName
                    ?: inherited(field, COSName.V) as? COSName
                FormField(name, label, FieldKind.TICK, page, area, value?.name ?: OFF, on = onValue(widget) ?: return null)
            }
            is PDChoice -> FormField(
                name, label, FieldKind.CHOICE, page, area, field.value.firstOrNull().orEmpty(), options = field.optionsExportValues
            )
            else -> null
        }
    }

    private fun inherited(field: PDField, key: COSName): Any? =
        generateSequence(field.parent as PDField?) { it.parent }.firstNotNullOfOrNull { it.cosObject.getDictionaryObject(key) }

    /** The name of the ticked look of a box. */
    private fun onValue(widget: PDAnnotationWidget): String? {
        val normal = widget.appearance?.normalAppearance ?: return null
        if (!normal.isSubDictionary) return null
        return normal.subDictionary.keys.firstOrNull { it.name != OFF }?.name
    }

    /**
     * Saves [state] on top of [source]. Pages with something redacted are replaced by a picture of
     * themselves with the hidden parts painted out, so nothing below remains in the file.
     */
    fun save(source: File, state: EditState, pictures: (String) -> Bitmap?, temporary: () -> File, out: File) {
        val hidden = state.marks.filter { it.kind == MarkKind.REDACT }.groupBy({ it.page }, { it.area })
        val visible = state.marks.filter { it.kind != MarkKind.REDACT }.toMutableList()
        PdfEngine.open(source).use { document ->
            visible.addAll(0, fill(document, state.fields))
            // The redacted copy cannot keep live form boxes: they hold their text a second time.
            if (hidden.isNotEmpty()) flatten(document)
            draw(document, visible, pictures)
            if (hidden.isEmpty()) return document.save(out)
            val between = temporary()
            try {
                document.save(between)
                redact(between, hidden, out)
            } finally {
                between.delete()
            }
        }
    }

    /** Fills the form. Returns text the form's own font cannot show, to be drawn on the page instead. */
    private fun fill(document: PDDocument, values: Map<String, String>): List<Mark> {
        val form = document.documentCatalog.acroForm ?: return emptyList()
        if (values.isEmpty()) return emptyList()
        val drawn = mutableListOf<Mark>()
        val pages = widgetPages(document)
        // Otherwise each app draws the values its own way, and some not at all.
        if (form.needAppearances) {
            form.needAppearances = false
            form.fieldTree.toList().forEach { field -> runCatching { form.refreshAppearances(listOf(field)) } }
        }
        // An XFA copy of the form would still show the old values.
        form.cosObject.removeItem(COSName.getPDFName("XFA"))
        for ((name, value) in values) {
            val field = form.getField(name) as? PDTerminalField ?: continue
            if (field is PDCheckBox || field is PDRadioButton) {
                field.cosObject.setItem(COSName.V, COSName.getPDFName(value))
                field.widgets.forEach {
                    it.cosObject.setItem(COSName.AS, COSName.getPDFName(if (onValue(it) == value) value else OFF))
                }
                continue
            }
            try {
                field.setValue(value)
            } catch (e: Exception) {
                if (e !is IOException && e !is IllegalArgumentException && e !is IllegalStateException) throw e
                val multiline = field is PDTextField && field.isMultiline
                for (widget in field.widgets) {
                    val index = pages[widget.cosObject] ?: continue
                    val page = document.getPage(index)
                    drawn += TextArt.inField(index, value, PdfEngine.shownArea(page, widget.rectangle), multiline)
                    page.annotations = page.annotations.filter { it.cosObject != widget.cosObject }
                }
                remove(form, field)
            }
        }
        return drawn
    }

    private fun remove(form: PDAcroForm, field: PDField) {
        val parent = field.parent
        val list = if (parent != null) parent.cosObject.getDictionaryObject(COSName.KIDS)
        else form.cosObject.getDictionaryObject(COSName.FIELDS)
        (list as? COSArray)?.removeObject(field.cosObject)
    }

    private fun flatten(document: PDDocument) {
        document.documentCatalog.acroForm?.let { form ->
            form.cosObject.removeItem(COSName.getPDFName("XFA"))
            form.flatten()
        }
        document.pages.forEach { page -> page.annotations = page.annotations.filter { it !is PDAnnotationWidget } }
        document.documentCatalog.cosObject.removeItem(COSName.ACRO_FORM)
    }

    private fun draw(document: PDDocument, marks: List<Mark>, pictures: (String) -> Bitmap?) {
        val stored = mutableMapOf<String, PDImageXObject>()
        for ((index, group) in marks.groupBy { it.page }) {
            val page = document.getPage(index)
            val height = PdfEngine.shownSize(page).height
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { content ->
                content.transform(PdfEngine.asShown(page))
                for (mark in group) {
                    content.saveGraphicsState()
                    draw(document, content, mark, height) {
                        stored[it] ?: LosslessFactory.createFromImage(document, pictures(it) ?: throw IOException("Picture is gone"))
                            .also { image -> stored[it] = image }
                    }
                    content.restoreGraphicsState()
                }
            }
        }
    }

    private fun draw(
        document: PDDocument, content: PDPageContentStream, mark: Mark, height: Float, picture: (String) -> PDImageXObject
    ) {
        val points = MarkMath.onPage(mark)
        val area = mark.area
        fun y(value: Float) = height - value
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            content.moveTo(x1, y(y1))
            content.lineTo(x2, y(y2))
        }
        val red = Color.red(mark.color)
        val green = Color.green(mark.color)
        val blue = Color.blue(mark.color)
        content.setStrokingColor(red, green, blue)
        content.setNonStrokingColor(red, green, blue)
        content.setLineWidth(mark.size)
        content.setLineCapStyle(1)
        content.setLineJoinStyle(1)
        fun image(image: PDImageXObject) = content.drawImage(image, area.left, y(area.bottom), area.width, area.height)
        when (mark.kind) {
            MarkKind.TEXT -> image(LosslessFactory.createFromImage(document, TextArt.bitmap(mark)))
            MarkKind.PICTURE -> image(picture(mark.picture))
            MarkKind.HIGHLIGHT -> {
                content.setGraphicsStateParameters(PDExtendedGraphicsState().apply { blendMode = BlendMode.MULTIPLY })
                for (i in points.indices step 4) {
                    content.addRect(points[i], y(points[i + 3]), points[i + 2] - points[i], points[i + 3] - points[i + 1])
                }
                content.fill()
            }
            MarkKind.UNDERLINE, MarkKind.STRIKE -> for (i in points.indices step 4) {
                val at = MarkPainter.textLine(mark.kind, points[i + 1], points[i + 3])
                content.setLineWidth(MarkPainter.textLineWidth(points[i + 1], points[i + 3]))
                line(points[i], at, points[i + 2], at)
                content.stroke()
            }
            MarkKind.RECTANGLE -> {
                content.addRect(area.left, y(area.bottom), area.width, area.height)
                content.stroke()
            }
            MarkKind.OVAL -> {
                // Four curves that together are as good as a circle.
                val rx = area.width / 2
                val ry = area.height / 2
                val cx = area.centerX
                val cy = y(area.centerY)
                val k = 0.5523f
                content.moveTo(cx + rx, cy)
                content.curveTo(cx + rx, cy + ry * k, cx + rx * k, cy + ry, cx, cy + ry)
                content.curveTo(cx - rx * k, cy + ry, cx - rx, cy + ry * k, cx - rx, cy)
                content.curveTo(cx - rx, cy - ry * k, cx - rx * k, cy - ry, cx, cy - ry)
                content.curveTo(cx + rx * k, cy - ry, cx + rx, cy - ry * k, cx + rx, cy)
                content.closeAndStroke()
            }
            MarkKind.PEN -> {
                content.moveTo(points[0], y(points[1]))
                for (i in 2 until points.size step 2) content.lineTo(points[i], y(points[i + 1]))
                if (points.size == 2) content.lineTo(points[0] + 0.1f, y(points[1]))
                content.stroke()
            }
            MarkKind.LINE, MarkKind.ARROW -> {
                line(points[0], points[1], points[2], points[3])
                if (mark.kind == MarkKind.ARROW) {
                    val head = MarkMath.arrowHead(points[0], points[1], points[2], points[3], mark.size)
                    line(points[2], points[3], head[0], head[1])
                    line(points[2], points[3], head[2], head[3])
                }
                content.stroke()
            }
            MarkKind.REDACT -> Unit
        }
    }

    private fun redact(file: File, hidden: Map<Int, List<Area>>, out: File) = PdfEngine.open(file).use { document ->
        // What each other page really uses. One that cannot be read is turned into a picture too.
        val used = mutableMapOf<Int, MutableSet<COSName>>()
        val flat = hidden.toMutableMap()
        document.pages.forEachIndexed { index, page ->
            if (index in hidden) return@forEachIndexed
            try {
                used[index] = names(PDFStreamParser(page))
            } catch (e: IOException) {
                flat[index] = emptyList()
            }
        }
        PageRender(file).use { render ->
            for ((index, areas) in flat) replace(document, document.getPage(index), index, areas, render)
        }
        clean(document, used)
        document.save(out)
    }

    /** The page object stays, because links may point to it, but everything it held goes. */
    private fun replace(document: PDDocument, page: PDPage, index: Int, areas: List<Area>, render: PageRender) {
        val size = PdfEngine.shownSize(page)
        val pixels = minOf(size.width * 200 / 72, 3000f, 3000f * size.width / size.height).toInt().coerceAtLeast(1)
        val bitmap = render.draw(index, pixels) ?: throw IOException("Page cannot be drawn")
        val canvas = Canvas(bitmap)
        val black = Paint().apply { color = Color.BLACK }
        val x = bitmap.width / size.width
        val y = bitmap.height / size.height
        // A pixel more on each side, so no blurred edge of a letter is left.
        for (area in areas) canvas.drawRect(area.left * x - 1, area.top * y - 1, area.right * x + 1, area.bottom * y + 1, black)
        bitmap.setHasAlpha(false)

        val entries = page.cosObject
        entries.keySet().toList().filter { it != COSName.TYPE && it != COSName.PARENT }.forEach { entries.removeItem(it) }
        page.mediaBox = PDRectangle(size.width, size.height)
        page.cropBox = page.mediaBox
        page.rotation = 0
        page.resources = PDResources()
        val image = JPEGFactory.createFromImage(document, bitmap, 0.85f)
        PDPageContentStream(document, page).use { it.drawImage(image, 0f, 0f, size.width, size.height) }
        bitmap.recycle()
    }

    /** Drops every other place where a copy of the hidden content could be kept. */
    private fun clean(document: PDDocument, used: Map<Int, MutableSet<COSName>>) {
        val catalog = document.documentCatalog.cosObject
        val names = catalog.getDictionaryObject(COSName.NAMES) as? COSDictionary
        catalog.keySet().toList().filter { it.name !in KEPT_CATALOG }.forEach { catalog.removeItem(it) }
        names?.getItem(COSName.DESTS)?.let { links ->
            catalog.setItem(COSName.NAMES, COSDictionary().apply { setItem(COSName.DESTS, links) })
        }
        document.documentInformation = PDDocumentInformation()

        val seen = mutableSetOf<COSDictionary>()
        document.pages.forEachIndexed { index, page ->
            val entries = page.cosObject
            used[index]?.let { wanted ->
                // Values from the page tree are written on the page, because the tree is cleaned below.
                val box = page.mediaBox
                val crop = page.cropBox
                val rotation = page.rotation
                page.mediaBox = box
                page.cropBox = crop
                page.rotation = rotation
                // Lists shared by all pages also name the pictures of the redacted ones.
                val resources = page.resources?.cosObject ?: COSDictionary()
                entries.setItem(COSName.RESOURCES, keepUsed(resources, wanted, seen))
                entries.keySet().toList().filter { it.name in DROPPED_PAGE }.forEach { entries.removeItem(it) }
                page.annotations.forEach { note ->
                    note.cosObject.removeItem(COSName.getPDFName("IRT"))
                    note.cosObject.removeItem(COSName.getPDFName("StructParent"))
                    note.cosObject.setItem(COSName.P, entries)
                }
            }
        }
        document.pages.forEach { page ->
            var node = page.cosObject.getDictionaryObject(COSName.PARENT) as? COSDictionary
            while (node != null && seen.add(node)) {
                val tree = node
                tree.keySet().toList().filter { it.name !in KEPT_TREE }.forEach { tree.removeItem(it) }
                node = tree.getDictionaryObject(COSName.PARENT) as? COSDictionary
            }
        }
    }

    /** Every name that a piece of page content mentions. */
    private fun names(parser: PDFStreamParser): MutableSet<COSName> {
        parser.parse()
        val found = mutableSetOf<COSName>()
        for (token in parser.tokens) when (token) {
            is COSName -> found += token
            is Operator -> token.imageParameters?.let { values -> values.keySet().forEach { key ->
                (values.getDictionaryObject(key) as? COSName)?.let { found += it }
            } }
        }
        return found
    }

    /** A copy of [resources] with only what [used] names, also inside nested content. */
    private fun keepUsed(resources: COSDictionary, used: MutableSet<COSName>, seen: MutableSet<COSDictionary>): COSDictionary {
        val objects = resources.getDictionaryObject(COSName.XOBJECT) as? COSDictionary
        // Nested content without a list of its own uses this one.
        val waiting = ArrayDeque(used)
        while (waiting.isNotEmpty()) {
            val nested = objects?.getDictionaryObject(waiting.removeFirst()) as? COSStream ?: continue
            if (nested.getDictionaryObject(COSName.SUBTYPE) != COSName.FORM || nested.containsKey(COSName.RESOURCES)) continue
            names(PDFStreamParser(nested)).forEach { if (used.add(it)) waiting.add(it) }
        }
        val kept = COSDictionary()
        for (key in resources.keySet()) {
            val group = resources.getDictionaryObject(key)
            if (group !is COSDictionary) {
                kept.setItem(key, resources.getItem(key))
                continue
            }
            val part = COSDictionary()
            for (name in group.keySet()) {
                // Default colour spaces apply without being named.
                if (name !in used && !name.name.startsWith("Default")) continue
                part.setItem(name, group.getItem(name))
                val item = group.getDictionaryObject(name) as? COSDictionary ?: continue
                cleanNested(item, seen)
                (item.getDictionaryObject(COSName.SMASK) as? COSDictionary)
                    ?.let { it.getDictionaryObject(COSName.G) as? COSDictionary }?.let { cleanNested(it, seen) }
            }
            kept.setItem(key, part)
        }
        return kept
    }

    private fun cleanNested(item: COSDictionary, seen: MutableSet<COSDictionary>) {
        if (item !is COSStream || !seen.add(item)) return
        item.removeItem(COSName.getPDFName("PieceInfo"))
        item.removeItem(COSName.METADATA)
        val own = item.getDictionaryObject(COSName.RESOURCES) as? COSDictionary ?: return
        item.setItem(COSName.RESOURCES, keepUsed(own, names(PDFStreamParser(item)), seen))
    }

    private val KEPT_CATALOG = setOf(
        "Type", "Pages", "Version", "Lang", "PageLayout", "ViewerPreferences", "Dests", "OCProperties", "PageLabels"
    )
    private val KEPT_TREE = setOf("Type", "Kids", "Count", "Parent", "MediaBox", "CropBox", "Rotate")
    private val DROPPED_PAGE = setOf("StructParents", "PieceInfo", "Metadata", "Thumb", "B", "AA", "AF")
}
