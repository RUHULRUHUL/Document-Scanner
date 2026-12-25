package com.bugbd.pdfocr.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.bugbd.pdfocr.convert.Box
import com.bugbd.pdfocr.ocr.openPageSource
import com.bugbd.pdfocr.pdfedit.Area
import com.bugbd.pdfocr.pdfedit.PageSize
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.IOException

/** One page of a new document: where it comes from and how it is changed. */
data class PageRef(val file: File, val index: Int, val rotate: Int = 0, val crop: Crop = Crop())

data class PdfInfo(val title: String, val author: String, val subject: String, val keywords: String)

enum class Compression(val maxSide: Int, val quality: Float) {
    SMALL(1100, 0.5f), BALANCED(1600, 0.65f), BEST(2400, 0.8f)
}

/** A match on a page; the rectangle is in parts of the shown page, from its top left. */
data class Hit(val page: Int, val rect: RectF)

/**
 * Every change to a PDF. Each function reads plain (unprotected) files and writes a new one; the
 * originals are never touched. Call from a background thread.
 */
object PdfEngine {
    fun init(context: Context) = PDFBoxResourceLoader.init(context.applicationContext)

    internal fun memory() = MemoryUsageSetting.setupMixed(32L shl 20)

    internal fun open(file: File, password: String = ""): PDDocument = PDDocument.load(file, password, memory())

    fun isProtected(file: File): Boolean = try {
        open(file).use { it.isEncrypted }
    } catch (e: InvalidPasswordException) {
        true
    }

    /** False when the password is wrong. A PDF whose owner forbids changes stays protected. */
    fun unlock(file: File, password: String, out: File): Boolean {
        try {
            open(file, password).use {
                if (password.isEmpty() && !it.currentAccessPermission.canModify()) return false
                it.isAllSecurityToBeRemoved = true
                it.save(out)
            }
            return true
        } catch (e: InvalidPasswordException) {
            return false
        }
    }

    fun protect(file: File, password: String, out: File) = open(file).use {
        val policy = StandardProtectionPolicy(password, password, AccessPermission())
        policy.encryptionKeyLength = 256
        it.protect(policy)
        it.save(out)
    }

    fun pageCount(file: File): Int = open(file).use { it.numberOfPages }

    /** Merge, split, extract, delete, reorder, rotate, duplicate, insert and crop are all this. */
    fun build(pages: List<PageRef>, out: File) {
        require(pages.isNotEmpty())
        val sources = mutableMapOf<File, PDDocument>()
        try {
            PDDocument(memory()).use { target ->
                for (ref in pages) {
                    val source = sources.getOrPut(ref.file) { open(ref.file) }
                    val original = source.getPage(ref.index)
                    val page = target.importPage(original)
                    page.resources = original.resources
                    page.mediaBox = original.mediaBox
                    val rotation = Math.floorMod(original.rotation + ref.rotate, 360)
                    page.rotation = rotation
                    val box = original.cropBox
                    val cut = ref.crop.unrotated(rotation)
                    page.cropBox = PDRectangle(
                        box.lowerLeftX + box.width * cut.left,
                        box.lowerLeftY + box.height * cut.bottom,
                        box.width * (1 - cut.left - cut.right),
                        box.height * (1 - cut.top - cut.bottom)
                    )
                }
                target.save(out)
            }
        } finally {
            sources.values.forEach { it.close() }
        }
    }

    fun imagesToPdf(
        context: Context, images: List<Uri>, size: PaperSize, orientation: Orientation, margin: Float, out: File
    ) {
        PDDocument(memory()).use { document ->
            for (uri in images) {
                openPageSource(context.contentResolver, uri).use { source ->
                    for (index in 0 until source.pageCount) {
                        val bitmap = source.load(index).bitmap
                        val place = PdfMath.place(bitmap.width, bitmap.height, size, orientation, margin)
                        val page = PDPage(PDRectangle(place.pageWidth, place.pageHeight))
                        document.addPage(page)
                        // Already flattened onto white; otherwise a needless see-through layer is stored.
                        bitmap.setHasAlpha(false)
                        val image = JPEGFactory.createFromImage(document, bitmap, 0.85f)
                        PDPageContentStream(document, page).use {
                            it.drawImage(image, place.x, place.y, place.width, place.height)
                        }
                        bitmap.recycle()
                    }
                }
            }
            document.save(out)
        }
    }

    /** Shrinks the pictures inside. Text stays text. */
    fun compress(file: File, level: Compression, out: File) = open(file).use { document ->
        // A picture used on several pages is only redone once.
        val done = mutableMapOf<COSStream, PDImageXObject?>()
        val seen = mutableSetOf<COSStream>()

        fun shrink(resources: PDResources?) {
            resources ?: return
            for (name in resources.xObjectNames.toList()) {
                val item = resources.getXObject(name)
                if (item is PDFormXObject) {
                    if (seen.add(item.cosObject)) shrink(item.resources)
                    continue
                }
                // Stencils and see-through pictures would be damaged by JPEG.
                if (item !is PDImageXObject || item.isStencil) continue
                val stream = item.cosObject
                if (stream.containsKey(COSName.SMASK) || stream.containsKey(COSName.MASK)) continue
                if (stream !in done) done[stream] = smaller(document, item, level)
                done[stream]?.let { resources.put(name, it) }
            }
        }
        document.pages.forEach { shrink(it.resources) }
        document.save(out)
    }

    private fun smaller(document: PDDocument, image: PDImageXObject, level: Compression): PDImageXObject? {
        if (image.bitsPerComponent == 1) return null
        val bitmap = try {
            image.image
        } catch (e: IOException) {
            return null
        } ?: return null
        val scale = minOf(1f, level.maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(
            bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true
        ) else bitmap
        scaled.setHasAlpha(false)
        val result = JPEGFactory.createFromImage(document, scaled, level.quality)
        return result.takeIf { it.cosObject.length < image.cosObject.length }
    }

    fun stamp(file: File, watermark: String?, numbers: Boolean, out: File) = open(file).use { document ->
        // Drawn by Android, so Bangla, Arabic and every other script come out right.
        val mark = watermark?.takeIf { it.isNotBlank() }?.let { LosslessFactory.createFromImage(document, textBitmap(it)) }
        val count = document.numberOfPages
        document.pages.forEachIndexed { index, page ->
            val (width, height) = shownSize(page)
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { content ->
                // From here on, (0, 0) is the bottom left of the page as it is shown.
                content.transform(asShown(page))
                if (mark != null) {
                    content.saveGraphicsState()
                    content.transform(Matrix.getTranslateInstance(width / 2, height / 2))
                    content.transform(Matrix.getRotateInstance(Math.toRadians(45.0), 0f, 0f))
                    val drawn = minOf(width, height) * 0.9f
                    val tall = drawn * mark.height / mark.width
                    content.drawImage(mark, -drawn / 2, -tall / 2, drawn, tall)
                    content.restoreGraphicsState()
                }
                if (numbers) {
                    val text = "${index + 1} / $count"
                    val size = 11f
                    val length = PDType1Font.HELVETICA.getStringWidth(text) / 1000 * size
                    content.beginText()
                    content.setFont(PDType1Font.HELVETICA, size)
                    content.setNonStrokingColor(0, 0, 0)
                    content.newLineAtOffset((width - length) / 2, 18f)
                    content.showText(text)
                    content.endText()
                }
            }
        }
        document.save(out)
    }

    fun shownSize(page: PDPage): PageSize {
        val box = page.cropBox
        return if (page.rotation % 180 != 0) PageSize(box.height, box.width) else PageSize(box.width, box.height)
    }

    /** Makes (0, 0) the bottom left of the page as it is shown, whichever way it is turned. */
    internal fun asShown(page: PDPage): Matrix {
        val box = page.cropBox
        val x = box.lowerLeftX
        val y = box.lowerLeftY
        return when (Math.floorMod(page.rotation, 360)) {
            90 -> Matrix(0f, 1f, -1f, 0f, x + box.width, y)
            180 -> Matrix(-1f, 0f, 0f, -1f, x + box.width, y + box.height)
            270 -> Matrix(0f, -1f, 1f, 0f, x, y + box.height)
            else -> Matrix(1f, 0f, 0f, 1f, x, y)
        }
    }

    /** A point measured from the bottom left of the unturned page, as x, y from the top left of the shown one. */
    private fun shown(page: PDPage, x: Float, y: Float): Pair<Float, Float> {
        val box = page.cropBox
        return when (Math.floorMod(page.rotation, 360)) {
            90 -> y to x
            180 -> box.width - x to y
            270 -> box.height - y to box.width - x
            else -> x to box.height - y
        }
    }

    internal fun shownArea(page: PDPage, area: PDRectangle): Area {
        val box = page.cropBox
        val (x1, y1) = shown(page, area.lowerLeftX - box.lowerLeftX, area.lowerLeftY - box.lowerLeftY)
        val (x2, y2) = shown(page, area.upperRightX - box.lowerLeftX, area.upperRightY - box.lowerLeftY)
        return Area.between(x1, y1, x2, y2)
    }

    /** Where a letter is seen, also on turned pages and for slanted text. */
    private fun letterArea(page: PDPage, letter: TextPosition): Area {
        val matrix = letter.textMatrix
        val upX = matrix.getValue(1, 0)
        val upY = matrix.getValue(1, 1)
        val corners = listOf(matrix.translateX to matrix.translateY, letter.endX to letter.endY).flatMap { (x, y) ->
            listOf(-0.22f, 0.8f).map { shown(page, x + upX * it, y + upY * it) }
        }
        return Area(
            corners.minOf { it.first }, corners.minOf { it.second }, corners.maxOf { it.first }, corners.maxOf { it.second }
        )
    }

    fun pageSizes(file: File): List<PageSize> = open(file).use { document -> document.pages.map { shownSize(it) } }

    private fun textBitmap(text: String): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 120f
            color = Color.argb(70, 110, 110, 110)
            isFakeBoldText = true
        }
        val metrics = paint.fontMetrics
        val bitmap = Bitmap.createBitmap(
            (paint.measureText(text).toInt() + 20).coerceIn(1, 4000),
            (metrics.bottom - metrics.top).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        Canvas(bitmap).drawText(text, 10f, -metrics.top, paint)
        return bitmap
    }

    fun info(file: File): PdfInfo = open(file).use {
        val info = it.documentInformation
        PdfInfo(info.title.orEmpty(), info.author.orEmpty(), info.subject.orEmpty(), info.keywords.orEmpty())
    }

    fun setInfo(file: File, info: PdfInfo, out: File) = open(file).use {
        it.documentInformation.apply {
            title = info.title
            author = info.author
            subject = info.subject
            keywords = info.keywords
        }
        // An old XML copy of the details would contradict the new ones.
        it.documentCatalog.metadata = null
        it.save(out)
    }

    /** The words the PDF itself holds on one page, with their places. Empty for a scanned picture. */
    fun words(file: File, index: Int): List<Box> = open(file).use { document ->
        readWords(document, index) { letters ->
            Area(
                letters.minOf { it.xDirAdj }, letters.minOf { it.yDirAdj - it.heightDir },
                letters.maxOf { it.xDirAdj + it.widthDirAdj }, letters.maxOf { it.yDirAdj }
            )
        }
    }

    /** Like [words], but each word is where it is seen on the page. */
    fun shownWords(file: File, index: Int): List<Box> = open(file).use { shownWords(it, index) }

    fun shownWords(document: PDDocument, index: Int): List<Box> {
        val page = document.getPage(index)
        return readWords(document, index, splitAtSpaces = true) { letters -> letters.map { letterArea(page, it) }.reduce { a, b -> a.joined(b) } }
    }

    private fun readWords(
        document: PDDocument, index: Int, splitAtSpaces: Boolean = false, place: (List<TextPosition>) -> Area
    ): List<Box> {
        val words = mutableListOf<Box>()
        val letters = mutableListOf<TextPosition>()
        val word = StringBuilder()
        fun flush() {
            if (word.isNotBlank() && letters.isNotEmpty()) {
                val area = place(letters)
                words += Box(word.toString().trim(), area.left, area.top, area.right, area.bottom)
            }
            word.clear()
            letters.clear()
        }
        object : PDFTextStripper() {
            override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                if (!splitAtSpaces) {
                    word.append(text)
                    letters.addAll(textPositions)
                    return
                }
                // PdfBox only breaks at gaps; a typed space stays inside its "word".
                for (letter in textPositions) {
                    if (letter.unicode.isBlank()) flush()
                    else {
                        word.append(letter.unicode)
                        letters.add(letter)
                    }
                }
            }

            override fun writeWordSeparator() = flush()
            override fun writeLineSeparator() = flush()
        }.apply {
            sortByPosition = true
            startPage = index + 1
            endPage = index + 1
        }.getText(document)
        flush()
        return words
    }

    /** Looks through the text of each page. Scanned pages without a text layer have none. */
    fun search(file: File, query: String, cancelled: () -> Boolean = { false }): List<Hit> {
        val hits = mutableListOf<Hit>()
        open(file).use { document ->
            for (index in 0 until document.numberOfPages) {
                if (cancelled()) break
                val page = document.getPage(index)
                val (width, height) = shownSize(page)

                val line = StringBuilder()
                val positions = mutableListOf<TextPosition?>()
                fun flush() {
                    for (range in PdfMath.matches(line.toString(), query)) {
                        val letters = range.mapNotNull { positions.getOrNull(it) }
                        if (letters.isEmpty()) continue
                        val area = letters.map { letterArea(page, it) }.reduce { a, b -> a.joined(b) }
                        hits += Hit(index, RectF(area.left / width, area.top / height, area.right / width, area.bottom / height))
                    }
                    line.clear()
                    positions.clear()
                }
                object : PDFTextStripper() {
                    override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                        text.forEachIndexed { i, c ->
                            line.append(c)
                            positions.add(textPositions.getOrNull(i) ?: textPositions.lastOrNull())
                        }
                    }

                    override fun writeWordSeparator() {
                        line.append(' ')
                        positions.add(null)
                    }

                    override fun writeLineSeparator() = flush()
                }.apply {
                    sortByPosition = true
                    startPage = index + 1
                    endPage = index + 1
                }.getText(document)
                flush()
            }
        }
        return hits
    }
}
