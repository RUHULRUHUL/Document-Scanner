package com.bugbd.pdfocr.importer

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.local_bd.ScannerDB
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

enum class FileKind(val extension: String, val mime: String) {
    PDF("pdf", "application/pdf"),
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp");

    companion object {
        val MIME_TYPES = entries.map { it.mime }.toTypedArray()

        /** Decided by the first bytes: names and declared types are often wrong. */
        fun of(head: ByteArray): FileKind? {
            fun has(at: Int, vararg bytes: Int) =
                head.size >= at + bytes.size && bytes.indices.all { head[at + it] == bytes[it].toByte() }
            return when {
                has(0, 0x25, 0x50, 0x44, 0x46) -> PDF
                has(0, 0xFF, 0xD8, 0xFF) -> JPEG
                has(0, 0x89, 0x50, 0x4E, 0x47) -> PNG
                has(0, 0x52, 0x49, 0x46, 0x46) && has(8, 0x57, 0x45, 0x42, 0x50) -> WEBP
                else -> null
            }
        }
    }
}

enum class ImportStatus { READY, DUPLICATE, DAMAGED, PROTECTED, UNSUPPORTED, TOO_LARGE, UNREADABLE }

/** A chosen file, copied aside and checked. [temporary] exists only when it can be imported. */
data class Candidate(
    val name: String,
    val size: Long,
    val status: ImportStatus,
    val kind: FileKind? = null,
    val temporary: File? = null,
    val pages: Int = 0
) {
    val usable get() = temporary != null
}

object Imports {
    const val MAX_BYTES = 200L * 1024 * 1024
    private const val FOLDER = "import"

    fun folder(context: Context) = File(context.cacheDir, FOLDER)

    /** Only files another app shares through Android. Never our own storage, never a plain path. */
    fun accepts(context: Context, uri: Uri) =
        uri.scheme == "content" && uri.authority != "${context.packageName}.provider"

    /** A safe file name with the extension that matches what the file really is. */
    fun safeName(shown: String?, kind: FileKind, now: Long = System.currentTimeMillis()): String {
        // The name comes from another app, so it must not be able to point outside our folder.
        val name = shown?.substringAfterLast('/')?.substringAfterLast('\\')?.trim()?.trimStart('.').orEmpty()
        val base = (if ('.' in name) name.substringBeforeLast('.') else name).take(90).ifBlank { "Import_$now" }
        return "$base.${kind.extension}"
    }

    private fun shownName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Sizes and content of the documents already in the library, to spot a second copy. */
    class Existing(private val bySize: Map<Long, List<File>>) {
        private val hashes = mutableMapOf<File, String>()
        private val added = mutableSetOf<String>()

        fun contains(file: File): Boolean {
            val wanted = hash(file)
            val known = wanted in added ||
                bySize[file.length()].orEmpty().any { hashes.getOrPut(it) { hash(it) } == wanted }
            added += wanted
            return known
        }
    }

    suspend fun existing(context: Context): Existing {
        val files = ScannerDB.getInstance(context).scannerDao().allScanFiles()
            .filter { it.deletedAt == 0L }
            .mapNotNull { DocumentStore.fileFor(context, it.fileUrl) }
            .filter { it.isFile }
        return Existing(files.groupBy { it.length() })
    }

    /** Copies one file into [session] and checks it. Stops quickly when cancelled. */
    suspend fun inspect(context: Context, uri: Uri, session: File, index: Int, existing: Existing): Candidate {
        val shown = shownName(context, uri)
        val plain = shown?.substringAfterLast('/').orEmpty()
        val file = File(session.apply { mkdirs() }, "$index.tmp")
        fun refuse(status: ImportStatus, size: Long = 0): Candidate {
            file.delete()
            return Candidate(plain, size, status)
        }
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return refuse(ImportStatus.UNREADABLE)
            var total = 0L
            input.use { from ->
                file.outputStream().use { to ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = from.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) return refuse(ImportStatus.TOO_LARGE, total)
                        to.write(buffer, 0, read)
                    }
                }
            }
        } catch (e: java.io.IOException) {
            return refuse(ImportStatus.UNREADABLE)
        } catch (e: SecurityException) {
            return refuse(ImportStatus.UNREADABLE)
        }
        if (file.length() == 0L) return refuse(ImportStatus.DAMAGED)
        val head = ByteArray(12)
        val read = file.inputStream().use { it.read(head) }
        val kind = FileKind.of(head.copyOf(read.coerceAtLeast(0))) ?: return refuse(ImportStatus.UNSUPPORTED, file.length())
        val pages = try {
            pages(file, kind)
        } catch (e: SecurityException) {
            return Candidate(safeName(shown, kind), file.length(), ImportStatus.PROTECTED, kind, file, 0)
        } catch (e: Exception) {
            0
        }
        if (pages == 0) return refuse(ImportStatus.DAMAGED, file.length())
        val status = if (existing.contains(file)) ImportStatus.DUPLICATE else ImportStatus.READY
        return Candidate(safeName(shown, kind), file.length(), status, kind, file, pages)
    }

    private fun pages(file: File, kind: FileKind): Int {
        if (kind == FileKind.PDF) {
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { it.pageCount }
            }
        }
        val options = BitmapFactory.Options().apply { inSampleSize = 8 }
        val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return 0
        bitmap.recycle()
        return 1
    }
}
