package com.bugbd.pdfocr.library

import com.bugbd.pdfocr.settings.AppSettings
import android.content.Context
import androidx.core.net.toUri
import com.bugbd.pdfocr.editor.Project
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.Folder
import com.bugbd.pdfocr.model.ScanFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Changes to the library. Each works the same on one document and on many. */
class LibraryStore(private val context: Context, private val database: ScannerDB = ScannerDB.getInstance(context)) {
    private val dao = database.scannerDao()

    /** Reads each document again first, so a change never writes back stale details. */
    private suspend fun change(documents: List<ScanFile>, edit: (ScanFile) -> ScanFile) {
        documents.forEach { document -> dao.scanFile(document.id)?.let { dao.updateScanFile(edit(it)) } }
    }

    suspend fun favorite(documents: List<ScanFile>, on: Boolean) = change(documents) { it.copy(favorite = on) }

    suspend fun lock(documents: List<ScanFile>, on: Boolean) = change(documents) { it.copy(locked = on) }

    suspend fun tag(documents: List<ScanFile>, tags: String) =
        change(documents) { it.copy(tags = LibraryRules.tags(tags).joinToString(", ")) }

    /** Numbered in the order given. Returns how many could be renamed. */
    suspend fun rename(documents: List<ScanFile>, name: String): Int = withContext(Dispatchers.IO) {
        documents.zip(LibraryRules.numbered(name, documents.size)).count { (document, new) ->
            val current = dao.scanFile(document.id) ?: return@count false
            val renamed = DocumentStore.rename(context, current, new) ?: return@count false
            dao.updateScanFile(renamed)
            true
        }
    }

    suspend fun move(documents: List<ScanFile>, folderId: Int) = change(documents) { it.copy(folderId = folderId) }

    suspend fun trash(documents: List<ScanFile>, now: Long = System.currentTimeMillis()) =
        change(documents) { it.copy(deletedAt = now) }

    /** A document whose folder is gone comes back to the top of the library. */
    suspend fun restore(documents: List<ScanFile>) {
        val folders = dao.allFolders().map { it.id }.toSet()
        change(documents) { it.copy(deletedAt = 0, folderId = if (it.folderId in folders) it.folderId else 0) }
    }

    suspend fun deleteForever(documents: List<ScanFile>) = withContext(Dispatchers.IO) {
        documents.forEach { document ->
            DocumentStore.delete(context, document.fileUrl)
            Project.delete(context, document.id)
            dao.deleteFile(document)
        }
    }

    /** Deletes what has been in the Trash longer than [days]; 0 deletes nothing. */
    suspend fun purge(now: Long = System.currentTimeMillis(), days: Int = AppSettings(context).trashDays) =
        deleteForever(expired(now, days))

    suspend fun expired(now: Long, days: Int): List<ScanFile> =
        dao.allScanFiles().filter { LibraryRules.expired(it.deletedAt, now, days) }

    /** Full copies, including the pages that can be edited. Returns how many could be copied. */
    suspend fun copy(documents: List<ScanFile>, folderId: Int): Int = withContext(Dispatchers.IO) {
        documents.count { document ->
            runCatching {
                val file = DocumentStore.import(context, document.fileUrl.toUri(), document.fileName)
                val id = dao.insertScanFile(
                    document.copy(
                        id = 0, fileName = file.name, fileUrl = DocumentStore.uriFor(context, file).toString(),
                        folderId = folderId, favorite = false, deletedAt = 0, openedAt = 0,
                        time = System.currentTimeMillis()
                    )
                ).toInt()
                Project.duplicate(context, document.id, id)
            }.isSuccess
        }
    }

    suspend fun createFolder(name: String, parentId: Int) =
        dao.insertFolder(Folder(name = name.trim(), parentId = parentId)).toInt()

    suspend fun updateFolder(folder: Folder) = dao.updateFolder(folder)

    /** Its documents, also those of folders inside it, go to the trash; locked ones stay locked. */
    suspend fun deleteFolder(folder: Folder) {
        val folders = dao.allFolders()
        val inside = LibraryRules.subtree(folder.id, folders)
        val now = System.currentTimeMillis()
        dao.allScanFiles().filter { it.folderId in inside }.forEach { document ->
            dao.updateScanFile(
                document.copy(
                    deletedAt = if (document.deletedAt > 0) document.deletedAt else now,
                    locked = LibraryRules.locked(document, folders),
                    folderId = 0
                )
            )
        }
        folders.filter { it.id in inside }.forEach { dao.deleteFolder(it) }
    }
}
