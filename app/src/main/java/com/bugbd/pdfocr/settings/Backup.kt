package com.bugbd.pdfocr.settings

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.bugbd.pdfocr.editor.Project
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.Folder
import com.bugbd.pdfocr.model.ScanFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The library in one zip file the user keeps wherever they like: documents, folders and the editable
 * pages. It is not password protected. Restoring only adds; nothing already in the app is replaced.
 */
object Backup {
    data class Result(val done: Int, val skipped: Int)

    private const val INDEX = "backup.json"
    private const val VERSION = 1
    private val ENTRY = Regex("""documents/\d+|pages/\d+/[A-Za-z0-9_-][A-Za-z0-9._-]*""")

    suspend fun write(context: Context, target: Uri, database: ScannerDB = ScannerDB.getInstance(context)): Result {
        val dao = database.scannerDao()
        val documents = dao.allScanFiles()
        // Documents that can no longer be opened are left out and counted, not allowed to stop the rest.
        val readable = documents.filter { document ->
            runCatching { context.contentResolver.openInputStream(document.fileUrl.toUri())!!.use { it.read() } }.isSuccess
        }
        val index = JSONObject()
            .put("version", VERSION)
            .put("folders", JSONArray(dao.allFolders().map {
                JSONObject().put("id", it.id).put("name", it.name).put("parent", it.parentId).put("locked", it.locked)
            }))
            .put("documents", JSONArray(readable.map {
                JSONObject().put("id", it.id).put("name", it.fileName).put("time", it.time)
                    .put("folder", it.folderId).put("tags", it.tags).put("favorite", it.favorite)
                    .put("locked", it.locked).put("deletedAt", it.deletedAt).put("openedAt", it.openedAt)
                    .putOpt("text", it.textContent)
            }))
        val output = context.contentResolver.openOutputStream(target, "w") ?: throw IOException("Cannot write")
        ZipOutputStream(output.buffered()).use { zip ->
            fun add(name: String, write: () -> Unit) {
                zip.putNextEntry(ZipEntry(name))
                write()
                zip.closeEntry()
            }
            // First, so a restore can tell at once that this is a backup.
            add(INDEX) { zip.write(index.toString().toByteArray()) }
            readable.forEach { document ->
                add("documents/${document.id}") {
                    context.contentResolver.openInputStream(document.fileUrl.toUri())!!.use { it.copyTo(zip) }
                }
                File(Project.root(context), "doc-${document.id}").listFiles()?.filter { it.isFile }?.forEach { page ->
                    add("pages/${document.id}/${page.name}") { page.inputStream().use { it.copyTo(zip) } }
                }
            }
        }
        return Result(readable.size, documents.size - readable.size)
    }

    /** Documents already in the app (same name, time and size) are skipped. */
    suspend fun restore(context: Context, source: Uri, database: ScannerDB = ScannerDB.getInstance(context)): Result {
        val staging = staging(context)
        try {
            val index = unpack(context, source, staging)
            val dao = database.scannerDao()
            val folders = restoreFolders(index.getJSONArray("folders").objects(), database)
            val have = dao.allScanFiles().map {
                Triple(it.fileName, it.time, DocumentStore.fileFor(context, it.fileUrl)?.length() ?: -1L)
            }.toSet()
            var done = 0
            var skipped = 0
            for (saved in index.getJSONArray("documents").objects()) {
                val old = saved.getInt("id")
                val data = File(staging, "documents/$old")
                val name = File(saved.getString("name")).name
                val time = saved.getLong("time")
                if (!data.isFile || Triple(name, time, data.length()) in have) {
                    skipped++
                    continue
                }
                val file = DocumentStore.import(context, Uri.fromFile(data), name)
                val id = dao.insertScanFile(
                    ScanFile(
                        fileName = file.name, fileUrl = DocumentStore.uriFor(context, file).toString(), time = time,
                        folderId = folders[saved.getInt("folder")] ?: 0, tags = saved.getString("tags"),
                        favorite = saved.getBoolean("favorite"), locked = saved.getBoolean("locked"),
                        deletedAt = saved.getLong("deletedAt"), openedAt = saved.getLong("openedAt"),
                        textContent = if (saved.has("text")) saved.getString("text") else null
                    )
                ).toInt()
                val pages = File(staging, "pages/$old")
                val kept = File(Project.root(context), "doc-$id")
                kept.deleteRecursively()
                if (pages.isDirectory) pages.copyRecursively(kept)
                done++
            }
            return Result(done, skipped)
        } finally {
            staging.deleteRecursively()
        }
    }

    /** Folders with the same name in the same place are joined. Returns old id to new id. */
    private suspend fun restoreFolders(saved: List<JSONObject>, database: ScannerDB): Map<Int, Int> {
        val dao = database.scannerDao()
        val ids = mutableMapOf(0 to 0)
        val waiting = saved.toMutableList()
        while (waiting.isNotEmpty()) {
            // Parents before children; a folder whose parent is missing goes to the top.
            val folder = waiting.firstOrNull { it.getInt("parent") in ids } ?: waiting.first()
            waiting.remove(folder)
            val parent = ids[folder.getInt("parent")] ?: 0
            val name = folder.getString("name")
            val locked = folder.getBoolean("locked")
            val same = dao.allFolders().firstOrNull { it.parentId == parent && it.name == name }
            ids[folder.getInt("id")] = if (same != null) {
                // Joining must never take a lock away from what was locked.
                if (locked && !same.locked) dao.updateFolder(same.copy(locked = true))
                same.id
            } else {
                dao.insertFolder(Folder(name = name, parentId = parent, locked = locked)).toInt()
            }
        }
        return ids
    }

    private fun unpack(context: Context, source: Uri, staging: File): JSONObject {
        val input = context.contentResolver.openInputStream(source) ?: throw IOException("Cannot read")
        ZipInputStream(input.buffered()).use { zip ->
            if (zip.nextEntry?.name != INDEX) throw NotABackup()
            val index = JSONObject(zip.readBytes().decodeToString())
            if (index.optInt("version") != VERSION) throw NotABackup()
            generateSequence { zip.nextEntry }.filter { ENTRY.matches(it.name) }.forEach { entry ->
                val file = File(staging, entry.name)
                file.parentFile?.mkdirs()
                file.outputStream().use { zip.copyTo(it) }
            }
            return index
        }
    }

    private fun staging(context: Context) = File(context.cacheDir, "backup").apply {
        deleteRecursively()
        mkdirs()
    }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    class NotABackup : IOException("Not a backup of this app")
}
