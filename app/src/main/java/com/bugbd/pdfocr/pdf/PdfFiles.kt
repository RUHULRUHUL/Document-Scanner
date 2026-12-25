package com.bugbd.pdfocr.pdf

import android.content.Context
import android.net.Uri
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.library.LibraryRules
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.model.ScanHistory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Where PDF tools find their input and leave their results. */
object PdfFiles {
    /** Working copies, including unlocked ones. Emptied when the app starts. */
    fun folder(context: Context) = File(context.cacheDir, "pdf").apply { mkdirs() }

    fun temp(context: Context): File = File.createTempFile("work", ".pdf", folder(context))

    fun clear(context: Context) = File(context.cacheDir, "pdf").deleteRecursively()

    /** The document as a private file; ones stored elsewhere are copied first. */
    suspend fun local(context: Context, url: String): File = withContext(Dispatchers.IO) {
        DocumentStore.fileFor(context, url)?.takeIf { it.isFile } ?: temp(context).also { copy ->
            val input = context.contentResolver.openInputStream(Uri.parse(url)) ?: throw IOException("Cannot open")
            input.use { from -> copy.outputStream().use { from.copyTo(it) } }
        }
    }

    /** PDFs the tools may offer: nothing in the Trash or behind a lock. */
    suspend fun library(context: Context): List<ScanFile> {
        val dao = ScannerDB.getInstance(context).scannerDao()
        val folders = dao.allFolders()
        return dao.allScanFiles()
            .filter { it.deletedAt == 0L && it.fileName.endsWith(".pdf", true) && !LibraryRules.locked(it, folders) }
            .sortedByDescending { it.time }
    }

    /** Lists [file] as a new document and returns the name it got. */
    suspend fun save(context: Context, file: File, name: String): String {
        val stored = withContext(Dispatchers.IO) { DocumentStore.import(context, Uri.fromFile(file), name) }
        val dao = ScannerDB.getInstance(context).scannerDao()
        val time = Utils.getCurrentTimeMills()
        dao.insertScanFile(
            ScanFile(fileName = stored.name, fileUrl = DocumentStore.uriFor(context, stored).toString(), time = time)
        )
        dao.insertScanHistory(ScanHistory(title = stored.name, description = context.getString(R.string.pdf_tools), time = time))
        file.delete()
        return stored.name
    }

    fun newName(source: String, suffix: String) = "${source.substringBeforeLast('.')}-$suffix.pdf"
}
