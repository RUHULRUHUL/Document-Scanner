package com.bugbd.pdfocr.helper

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.bugbd.pdfocr.model.ScanFile
import java.io.File
import java.io.IOException

/** Documents live in permanent private storage; the system never clears it, unlike the cache. */
object DocumentStore {
    private const val FOLDER = "documents"

    fun folder(context: Context) = File(context.filesDir, FOLDER).apply { mkdirs() }

    private fun authority(context: Context) = "${context.packageName}.provider"

    fun uriFor(context: Context, file: File): Uri = FileProvider.getUriForFile(context, authority(context), file)

    /** The private file behind [url], or null when the document is stored somewhere else. */
    fun fileFor(context: Context, url: String): File? {
        val uri = url.toUri()
        if (uri.authority != authority(context)) return null
        val path = uri.pathSegments
        if (path.size < 3 || path[0] != "files" || path[1] != FOLDER) return null
        return File(folder(context), path.drop(2).joinToString("/"))
    }

    /** A free file name in the private folder, so nothing is ever overwritten. */
    private fun freeFile(context: Context, name: String): File {
        val safe = name.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "document" }
        val dot = safe.lastIndexOf('.')
        val base = if (dot > 0) safe.substring(0, dot) else safe
        val extension = if (dot > 0) safe.substring(dot) else ""
        var file = File(folder(context), safe)
        var number = 2
        while (file.exists()) file = File(folder(context), "$base ($number)$extension").also { number++ }
        return file
    }

    /** A free file for a new document that would like to be called [name]. */
    fun newFile(context: Context, name: String): File = freeFile(context, name)

    /** Copies [source] into private storage. A failed copy leaves nothing behind. */
    fun import(context: Context, source: Uri, name: String): File {
        val target = freeFile(context, name)
        val partial = File(target.path + ".part")
        try {
            val input = context.contentResolver.openInputStream(source) ?: throw IOException("Cannot open source")
            input.use { from -> partial.outputStream().use { from.copyTo(it) } }
            if (partial.length() == 0L || !partial.renameTo(target)) throw IOException("Cannot store document")
            return target
        } finally {
            partial.delete()
        }
    }

    /** Removes the stored document itself, not only its entry in the list. */
    fun delete(context: Context, url: String) {
        val file = fileFor(context, url)
        if (file != null) {
            file.delete()
            return
        }
        // Exports in Downloads and older entries. A file that is already gone is not an error.
        runCatching { context.contentResolver.delete(url.toUri(), null, null) }
    }

    /** Returns the entry under its new name, keeping the original extension. */
    fun rename(context: Context, document: ScanFile, newName: String): ScanFile? {
        val extension = document.fileName.substringAfterLast('.', "")
        val name = if (extension.isEmpty() || newName.endsWith(".$extension", true)) newName else "$newName.$extension"
        if (name == document.fileName) return document
        val file = fileFor(context, document.fileUrl)
        if (file != null) {
            val target = freeFile(context, name)
            if (!file.renameTo(target)) return null
            return document.copy(fileName = target.name, fileUrl = uriFor(context, target).toString())
        }
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }
        val renamed = runCatching { context.contentResolver.update(document.fileUrl.toUri(), values, null, null) > 0 }
        return if (renamed.getOrDefault(false)) document.copy(fileName = name) else null
    }

    /**
     * Moves a document listed by an earlier version (in the cache) into private storage. Returns the
     * updated entry, or null when there is nothing to change or the file can no longer be found.
     */
    fun rescue(context: Context, document: ScanFile): ScanFile? {
        if (fileFor(context, document.fileUrl) != null) return null
        val uri = document.fileUrl.toUri()
        val inCache = uri.scheme == "file" && uri.path.orEmpty().contains("/cache/") ||
            uri.authority == authority(context) && uri.pathSegments.firstOrNull() != "files"
        if (!inCache) return null
        val sources = listOfNotNull(uri, publicCopy(context, uri.lastPathSegment.orEmpty()))
        for (source in sources) {
            val file = runCatching { import(context, source, document.fileName) }.getOrNull() ?: continue
            return document.copy(fileUrl = uriFor(context, file).toString())
        }
        return null
    }

    /** The copy the app saved outside its storage, for documents whose cache file is already gone. */
    private fun publicCopy(context: Context, name: String): Uri? {
        if (name.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val collections = listOf(MediaStore.Downloads.EXTERNAL_CONTENT_URI, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        for (collection in collections) {
            val id = runCatching {
                context.contentResolver.query(
                    collection, arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf(name), null
                )?.use { if (it.moveToFirst()) it.getLong(0) else null }
            }.getOrNull()
            if (id != null) return ContentUris.withAppendedId(collection, id)
        }
        return null
    }
}
