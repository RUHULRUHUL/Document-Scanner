package com.bugbd.pdfocr.smart

import com.bugbd.pdfocr.editor.Filter
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.bugbd.pdfocr.editor.FULL_PAGE
import com.bugbd.pdfocr.editor.PageEdit
import com.bugbd.pdfocr.editor.Project
import com.bugbd.pdfocr.editor.decodeOriginal
import com.bugbd.pdfocr.editor.renderPage
import java.io.File
import java.util.UUID
import kotlin.math.abs

private const val SHEET_WIDTH = 1654
private const val SHEET_HEIGHT = 2339
private const val PX_PER_MM = SHEET_WIDTH / 210f
private const val DETECT_SIDE = 240
private const val BOX_MARGIN = 0.08f
private const val CARD = "card.txt"
private const val FOLD_SLACK = 0.05f
private const val PAGE_REACH = 0.2f

/** Turns the pictures of a smart scan into the pages of a new draft. */
object SmartScan {
    /** [filter] replaces the look of a plain camera scan; the other modes keep the look made for them. */
    fun build(
        context: Context, mode: SmartMode, images: List<Uri>, card: CardSize = CardSize.BANK_CARD,
        autoCrop: Boolean = true, filter: Filter? = null, vertical: Boolean = false, twoPages: Boolean = true
    ): Project {
        val project = Project.newDraft(context)
        try {
            val spread = mode == SmartMode.BOOK && twoPages
            // Only the app camera's pictures are files; those of an open book were taken sideways.
            val shots = images.map { project.copyImage(context, it, layFlat = spread && it.scheme == "file") }
            fun cut() = if (autoCrop) shots.map { it.copy(crop = findPage(project, it) ?: FULL_PAGE) } else shots
            val pages = when (mode) {
                // Each side stays a page of its own, to be edited, until joinCard puts them on the sheet.
                SmartMode.ID_CARD -> shots.mapIndexed { at, shot ->
                    val ratio = if (vertical) 1 / card.ratio else card.ratio
                    shot.copy(crop = findCard(project, shot, ratio, images[at].scheme == "file"))
                }
                SmartMode.COLLAGE -> listOf(collage(project, shots))
                SmartMode.BOOK ->
                    if (spread) shots.flatMapIndexed { at, shot -> splitBook(project, shot, images[at].scheme == "file") }
                    else cut()
                // A photograph keeps its edges; everything else is cut to the page found in it.
                SmartMode.PHOTO -> shots
                else -> cut()
            }
            project.pages.addAll(pages.map { it.copy(filter = filter?.takeIf { mode == SmartMode.CAMERA } ?: mode.filter) })
            project.persist()
            if (mode == SmartMode.ID_CARD) File(project.folder, CARD).writeText(card.name)
            return project
        } catch (e: Throwable) {
            project.delete()
            throw e
        }
    }

    private fun gray(bitmap: Bitmap): IntArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return IntArray(pixels.size) {
            val p = pixels[it]
            (Color.red(p) * 77 + Color.green(p) * 150 + Color.blue(p) * 29) shr 8
        }
    }

    private fun findPage(project: Project, page: PageEdit): List<Float>? {
        val small = decodeOriginal(project.original(page), DETECT_SIDE)
        return Detect.page(gray(small), small.width, small.height).also { small.recycle() }
    }

    /** One picture of an open book becomes a left page and a right page sharing the same original. */
    private fun splitBook(project: Project, shot: PageEdit, fromCamera: Boolean): List<PageEdit> {
        var c = findPage(project, shot) ?: FULL_PAGE
        val small = decodeOriginal(project.original(shot), DETECT_SIDE)
        var at = Detect.gutter(gray(small), small.width, small.height)
        small.recycle()
        if (fromCamera) {
            // The fold was lined up with the guide, so a dark drawing elsewhere is not the fold.
            if (abs(at - 0.5f) > FOLD_SLACK) at = 0.5f
            // An outline that stays on one side of the fold is one page of the two, not the book.
            if (minOf(c[0], c[6]) > at - PAGE_REACH || maxOf(c[2], c[4]) < at + PAGE_REACH) c = FULL_PAGE
        }
        val share = ((at - c[0]) / (c[2] - c[0])).coerceIn(0.3f, 0.7f)
        val topX = c[0] + (c[2] - c[0]) * share
        val topY = c[1] + (c[3] - c[1]) * share
        val bottomX = c[6] + (c[4] - c[6]) * share
        val bottomY = c[7] + (c[5] - c[7]) * share
        return listOf(
            shot.copy(crop = listOf(c[0], c[1], topX, topY, bottomX, bottomY, c[6], c[7])),
            shot.copy(crop = listOf(topX, topY, c[2], c[3], c[4], c[5], bottomX, bottomY))
        )
    }

    private fun sheet(project: Project, draw: (Canvas, Paint) -> Unit): PageEdit {
        val bitmap = Bitmap.createBitmap(SHEET_WIDTH, SHEET_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        draw(canvas, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val name = "${UUID.randomUUID()}.jpg"
        File(project.folder, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
        return PageEdit(name)
    }

    /** Front and back at their real size on one A4 page. */
    /** The card whose sides still wait to be put on one page, or null for any other scan. */
    fun pendingCard(project: Project): CardSize? = File(project.folder, CARD).takeIf { it.isFile }
        ?.let { file -> CardSize.entries.firstOrNull { it.name == file.readText() } }

    /**
     * Puts the sides, as they were edited, on one A4 page at the real size of the card. A side that is
     * upright stays upright.
     */
    fun joinCard(project: Project) {
        val card = pendingCard(project) ?: return
        val joined = sheet(project) { canvas, paint ->
            val pictures = project.pages.map { renderPage(project.original(it), it, 1400) }
            val sizes = pictures.map {
                val upright = it.height > it.width
                val width = if (upright) card.heightMm else card.widthMm
                val height = if (upright) card.widthMm else card.heightMm
                width * PX_PER_MM to height * PX_PER_MM
            }
            val gap = CARD_GAP_MM * PX_PER_MM
            var top = (SHEET_HEIGHT - sizes.sumOf { it.second.toDouble() }.toFloat() - (sizes.size - 1) * gap) / 2
            pictures.zip(sizes).forEach { (picture, size) ->
                val (width, height) = size
                val left = (SHEET_WIDTH - width) / 2
                canvas.drawBitmap(picture, null, RectF(left, top, left + width, top + height), paint)
                picture.recycle()
                top += height + gap
            }
        }
        project.pages.clear()
        project.pages.add(joined)
        project.persist()
        File(project.folder, CARD).delete()
    }

    /**
     * Where the card is in one picture. A picture from the app's camera is searched around the box
     * first, where the card fills enough of it to be found, and is cut to the box when nothing is.
     */
    private fun findCard(project: Project, page: PageEdit, cardRatio: Float, fromCamera: Boolean): List<Float> {
        if (!fromCamera) return findPage(project, page) ?: FULL_PAGE
        val small = decodeOriginal(project.original(page), DETECT_SIDE * 2)
        val box = Detect.guide(cardRatio, small.width.toFloat() / small.height)
        val left = ((box[0] - BOX_MARGIN).coerceAtLeast(0f) * small.width).toInt()
        val top = ((box[1] - BOX_MARGIN).coerceAtLeast(0f) * small.height).toInt()
        val right = ((box[4] + BOX_MARGIN).coerceAtMost(1f) * small.width).toInt()
        val bottom = ((box[5] + BOX_MARGIN).coerceAtMost(1f) * small.height).toInt()
        val around = Bitmap.createBitmap(small, left, top, right - left, bottom - top)
        val found = Detect.page(gray(around), around.width, around.height)?.mapIndexed { i, value ->
            if (i % 2 == 0) (left + value * (right - left)) / small.width
            else (top + value * (bottom - top)) / small.height
        }
        if (around !== small) around.recycle()
        small.recycle()
        return found ?: findPage(project, page) ?: box
    }

    /** Several pictures in a grid on one A4 page, none of them stretched. */
    private fun collage(project: Project, shots: List<PageEdit>): PageEdit = sheet(project) { canvas, paint ->
        val columns = when {
            shots.size <= 2 -> 1
            shots.size <= 6 -> 2
            else -> 3
        }
        val rows = (shots.size + columns - 1) / columns
        val margin = 40f
        val cellWidth = (SHEET_WIDTH - margin * (columns + 1)) / columns
        val cellHeight = (SHEET_HEIGHT - margin * (rows + 1)) / rows
        shots.forEachIndexed { i, shot ->
            val picture = decodeOriginal(project.original(shot), 1200)
            val scale = minOf(cellWidth / picture.width, cellHeight / picture.height)
            val w = picture.width * scale
            val h = picture.height * scale
            val x = margin + (i % columns) * (cellWidth + margin) + (cellWidth - w) / 2
            val y = margin + (i / columns) * (cellHeight + margin) + (cellHeight - h) / 2
            canvas.drawBitmap(picture, null, RectF(x, y, x + w, y + h), paint)
            picture.recycle()
        }
    }
}
