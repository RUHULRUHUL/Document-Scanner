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

private const val SHEET_WIDTH = 1654
private const val SHEET_HEIGHT = 2339
private const val PX_PER_MM = SHEET_WIDTH / 210f
private const val DETECT_SIDE = 240

/** Turns the pictures of a smart scan into the pages of a new draft. */
object SmartScan {
    /** [filter] replaces the look of a plain camera scan; the other modes keep the look made for them. */
    fun build(
        context: Context, mode: SmartMode, images: List<Uri>, card: CardSize = CardSize.BANK_CARD,
        autoCrop: Boolean = true, filter: Filter? = null
    ): Project {
        val project = Project.newDraft(context)
        try {
            val shots = images.map { project.copyImage(context, it) }
            val pages = when (mode) {
                SmartMode.ID_CARD -> listOf(idSheet(project, shots, card))
                SmartMode.COLLAGE -> listOf(collage(project, shots))
                SmartMode.BOOK -> shots.flatMap { splitBook(project, it) }
                // A photograph keeps its edges; everything else is cut to the page found in it.
                SmartMode.PHOTO -> shots
                else -> if (autoCrop) shots.map { it.copy(crop = findPage(project, it) ?: FULL_PAGE) } else shots
            }
            project.pages.addAll(pages.map { it.copy(filter = filter?.takeIf { mode == SmartMode.CAMERA } ?: mode.filter) })
            project.persist()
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
    private fun splitBook(project: Project, shot: PageEdit): List<PageEdit> {
        val c = findPage(project, shot) ?: FULL_PAGE
        val small = decodeOriginal(project.original(shot), DETECT_SIDE)
        val at = Detect.gutter(gray(small), small.width, small.height)
        small.recycle()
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
    private fun idSheet(project: Project, shots: List<PageEdit>, card: CardSize): PageEdit = sheet(project) { canvas, paint ->
        val width = card.widthMm * PX_PER_MM
        val height = card.heightMm * PX_PER_MM
        val gap = 15 * PX_PER_MM
        var top = (SHEET_HEIGHT - shots.size * height - (shots.size - 1) * gap) / 2
        val left = (SHEET_WIDTH - width) / 2
        for (shot in shots) {
            var edit = shot.copy(crop = findPage(project, shot) ?: FULL_PAGE)
            var picture = renderPage(project.original(edit), edit, 1400)
            if (picture.height > picture.width) {
                picture.recycle()
                edit = edit.rotated()
                picture = renderPage(project.original(edit), edit, 1400)
            }
            canvas.drawBitmap(picture, null, RectF(left, top, left + width, top + height), paint)
            picture.recycle()
            top += height + gap
        }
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
