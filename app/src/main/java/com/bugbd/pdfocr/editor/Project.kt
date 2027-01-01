package com.bugbd.pdfocr.editor

import com.bugbd.pdfocr.settings.ImageQuality
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import com.bugbd.pdfocr.ocr.SearchablePdfWriter
import com.bugbd.pdfocr.ocr.openPageSource
import java.io.File
import java.io.IOException
import java.util.UUID

private const val A4_WIDTH_PT = 595
private const val DRAFT = "draft-"

/**
 * The pages behind a scanned document. It lives in private storage as the original images plus a small
 * list of edits, written after every change so nothing is lost if the app is closed. A new scan is a
 * draft; once saved, its folder is named after the document so it can be edited again.
 */
class Project private constructor(val folder: File, val pages: MutableList<PageEdit>) {
    val isDraft get() = folder.name.startsWith(DRAFT)

    fun original(page: PageEdit) = File(folder, page.file)

    fun persist() {
        val temporary = File(folder, "$LIST.tmp")
        temporary.writeText(pages.joinToString("\n") { it.encode() })
        if (!temporary.renameTo(File(folder, LIST))) throw IOException("Cannot save the page list")
    }

    /** Stores an image that is already upright, such as a page from the scanner, byte for byte. */
    fun copyScan(context: Context, source: Uri): PageEdit {
        val name = "${UUID.randomUUID()}.jpg"
        val input = context.contentResolver.openInputStream(source) ?: throw IOException("Cannot open the page")
        input.use { from -> File(folder, name).outputStream().use { from.copyTo(it) } }
        return PageEdit(name)
    }

    /** Stores a picture from the gallery, turned upright and no larger than a page needs. */
    fun copyImage(context: Context, source: Uri, layFlat: Boolean = false): PageEdit {
        val name = "${UUID.randomUUID()}.jpg"
        var bitmap = openPageSource(context.contentResolver, source).use { it.load(0).bitmap }
        // Taken with the phone held sideways, its top to the left, so the right edge belongs on top.
        if (layFlat && bitmap.height > bitmap.width) {
            val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(270f) }, true)
            bitmap.recycle()
            bitmap = turned
        }
        File(folder, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
        return PageEdit(name)
    }

    /** Writes the finished pages to [target] one at a time; the old file stays until the new one is whole. */
    fun export(target: File, quality: ImageQuality = ImageQuality.STANDARD, onPage: (Int) -> Unit = {}) {
        check(pages.isNotEmpty()) { "No pages" }
        target.parentFile?.mkdirs()
        val partial = File(target.path + ".part")
        try {
            partial.outputStream().buffered().use { output ->
                val writer = SearchablePdfWriter(output)
                val bytes = java.io.ByteArrayOutputStream()
                pages.forEachIndexed { index, page ->
                    onPage(index + 1)
                    val bitmap = renderPage(original(page), page, quality.side)
                    bytes.reset()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality.jpeg, bytes)
                    val height = (A4_WIDTH_PT.toLong() * bitmap.height / bitmap.width).toInt().coerceAtLeast(1)
                    writer.addPage(bytes.toByteArray(), bitmap.width, bitmap.height, A4_WIDTH_PT, height, emptyList())
                    bitmap.recycle()
                }
                writer.finish()
            }
            if (!partial.renameTo(target)) throw IOException("Cannot save the document")
        } finally {
            partial.delete()
        }
    }

    /** Removes images no page uses any more, then ties the folder to the saved document. */
    fun attachTo(context: Context, documentId: Int): Project {
        val used = pages.map { it.file }.toSet() + LIST
        folder.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
        val target = folderFor(context, documentId)
        if (folder != target) {
            target.deleteRecursively()
            if (!folder.renameTo(target)) throw IOException("Cannot keep the pages")
        }
        return Project(target, pages)
    }

    fun delete() {
        folder.deleteRecursively()
    }

    companion object {
        private const val LIST = "pages.txt"

        fun root(context: Context) = File(context.filesDir, "pages")

        private fun folderFor(context: Context, documentId: Int) = File(root(context), "doc-$documentId")

        fun newDraft(context: Context): Project {
            val folder = File(root(context), DRAFT + System.currentTimeMillis())
            if (!folder.mkdirs()) throw IOException("Cannot create a scan")
            return Project(folder, mutableListOf())
        }

        /** Null when the folder is missing or holds no usable page. */
        fun open(folder: File): Project? {
            val list = File(folder, LIST)
            if (!list.isFile) return null
            val pages = list.readLines().mapNotNull(PageEdit::decode).filter { File(folder, it.file).isFile }
            return if (pages.isEmpty()) null else Project(folder, pages.toMutableList())
        }

        fun byName(context: Context, name: String) = open(File(root(context), File(name).name))

        fun of(context: Context, documentId: Int) = open(folderFor(context, documentId))

        /** Copies the editable pages along with a duplicated document. */
        fun duplicate(context: Context, fromId: Int, toId: Int) {
            val from = folderFor(context, fromId)
            if (from.isDirectory) from.copyRecursively(folderFor(context, toId), overwrite = true)
        }

        fun delete(context: Context, documentId: Int) {
            folderFor(context, documentId).deleteRecursively()
        }

        /** The newest scan that was never saved, if any. */
        fun unsaved(context: Context): Project? = root(context).listFiles()
            ?.filter { it.name.startsWith(DRAFT) }
            ?.sortedByDescending { it.name }
            ?.firstNotNullOfOrNull { open(it) }
    }
}
