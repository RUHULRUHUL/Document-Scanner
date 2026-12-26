package com.bugbd.pdfocr

import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.editor.Project
import com.bugbd.pdfocr.helper.Constants
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.library.LibraryStore
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.Folder
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.settings.AppSettings
import com.bugbd.pdfocr.settings.Backup
import com.bugbd.pdfocr.settings.TextSize
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Uses its own databases, with document numbers far above any real one. */
@RunWith(AndroidJUnit4::class)
class SettingsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val names = listOf("backup-from", "backup-to")
    private val made = mutableListOf<File>()
    private val zip = File(context.cacheDir, "backup-test.zip")

    private fun open(name: String, firstId: Int): ScannerDB {
        context.deleteDatabase(name)
        val database = Room.databaseBuilder(context, ScannerDB::class.java, name).build()
        runBlocking {
            val dao = database.scannerDao()
            dao.insertScanFile(ScanFile(id = firstId))
            dao.deleteFile(ScanFile(id = firstId))
        }
        return database
    }

    private fun document(name: String, text: String): Pair<File, String> {
        val file = File(DocumentStore.folder(context), name).apply { writeText(text) }
        made += file
        return file to DocumentStore.uriFor(context, file).toString()
    }

    @After fun clean() {
        names.forEach { context.deleteDatabase(it) }
        made.forEach { it.delete() }
        made.filter { it.isDirectory }.forEach { it.deleteRecursively() }
        zip.delete()
        AppSettings(context).textSize = TextSize.NORMAL
    }

    @Test fun aBackupBringsBackDocumentsFoldersLocksAndPages() = runBlocking {
        val from = open(names[0], 910_000)
        val dao = from.scannerDao()
        val folder = dao.insertFolder(Folder(name = "Tax", locked = true)).toInt()
        val (_, url) = document("settings-test-a.pdf", "first")
        val id = dao.insertScanFile(
            ScanFile(fileName = "settings-test-a.pdf", fileUrl = url, time = 5, folderId = folder, tags = "home", favorite = true)
        ).toInt()
        dao.insertScanFile(ScanFile(fileName = "gone.pdf", fileUrl = "content://nowhere/gone", time = 6))
        val pages = File(Project.root(context), "doc-$id").apply { mkdirs() }
        made += pages
        File(pages, "pages.txt").writeText("page list")

        val written = Backup.write(context, Uri.fromFile(zip), from)
        assertEquals(Backup.Result(done = 1, skipped = 1), written)
        made.first().delete()
        pages.deleteRecursively()

        // Into a library that already has a folder of that name, unlocked.
        val to = open(names[1], 920_000)
        val other = to.scannerDao()
        other.insertFolder(Folder(name = "Tax"))
        assertEquals(Backup.Result(done = 1, skipped = 0), Backup.restore(context, Uri.fromFile(zip), to))
        val restored = other.allScanFiles().single()
        val file = DocumentStore.fileFor(context, restored.fileUrl)!!
        made += file
        val kept = File(Project.root(context), "doc-${restored.id}")
        made += kept
        assertEquals("first", file.readText())
        assertEquals("page list", File(kept, "pages.txt").readText())
        assertEquals("home", restored.tags)
        assertTrue(restored.favorite)
        val joined = other.allFolders().single()
        assertEquals(joined.id, restored.folderId)
        assertTrue("A locked folder must stay locked", joined.locked)

        // Restoring again adds nothing.
        assertEquals(Backup.Result(done = 0, skipped = 1), Backup.restore(context, Uri.fromFile(zip), to))
        from.close()
        to.close()
    }

    @Test fun anotherZipIsRefused() {
        ZipOutputStream(zip.outputStream()).use {
            it.putNextEntry(ZipEntry("documents/1"))
            it.write(1)
        }
        val database = open(names[1], 930_000)
        assertThrows(Backup.NotABackup::class.java) {
            runBlocking { Backup.restore(context, Uri.fromFile(zip), database) }
        }
        database.close()
    }

    @Test fun theTrashKeepsDocumentsForTheChosenTime() = runBlocking {
        val database = open(names[0], 940_000)
        val dao = database.scannerDao()
        val day = 24L * 60 * 60 * 1000
        val now = 1000 * day
        dao.insertScanFile(ScanFile(fileName = "old", fileUrl = "content://nowhere/old", deletedAt = now - 10 * day))
        val store = LibraryStore(context, database)
        store.purge(now, days = 30)
        store.purge(now, days = 0)
        assertEquals(1, dao.allScanFiles().size)
        store.purge(now, days = 7)
        assertEquals(0, dao.allScanFiles().size)
        database.close()
    }

    @Test fun theChosenTextSizeReachesTheScreens() {
        val normal = context.resources.configuration.fontScale
        AppSettings(context).textSize = TextSize.LARGEST
        // A first visit opens the scanner over the screen under test.
        PreferenceManager(context).set(Constants.isFirstTimeAutoCameraOpen, false)
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            screen.onActivity {
                assertEquals(normal * TextSize.LARGEST.scale, it.resources.configuration.fontScale, 0.01f)
                it.openTab(R.id.settingsFragment)
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            screen.recreate()
        }
    }
}
