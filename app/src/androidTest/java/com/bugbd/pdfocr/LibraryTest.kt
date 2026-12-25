package com.bugbd.pdfocr

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.library.LibraryStore
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Uses its own database, so the user's library is never touched. */
@RunWith(AndroidJUnit4::class)
class LibraryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "library-test"
    private val made = mutableListOf<File>()

    private fun open() = Room.databaseBuilder(context, ScannerDB::class.java, name)
        .addMigrations(ScannerDB.MIGRATION_1_2).build()

    @After fun clean() {
        context.deleteDatabase(name)
        made.forEach { it.delete() }
    }

    @Test fun anUpdateKeepsEveryDocument() = runBlocking {
        context.deleteDatabase(name)
        // The database exactly as version 1.1.6 created it.
        context.openOrCreateDatabase(name, 0, null).use { db ->
            listOf(
                "CREATE TABLE ScanModel (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `scanValue` TEXT NOT NULL, `time` INTEGER NOT NULL, `image` TEXT NOT NULL)",
                "CREATE TABLE ScanFile (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fileName` TEXT NOT NULL, `fileUrl` TEXT NOT NULL, `filePath` TEXT NOT NULL, `time` INTEGER NOT NULL)",
                "CREATE TABLE WifiNetwork (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `SSID` TEXT NOT NULL, `BSSID` TEXT NOT NULL, `capabilities` TEXT NOT NULL, `frequency` INTEGER NOT NULL, `level` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, `password` TEXT NOT NULL)",
                "CREATE TABLE ScanHistory (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `time` INTEGER NOT NULL)",
                "CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
                "INSERT INTO room_master_table VALUES(42, 'af0c56dd13a42af3bbb2ca5890a52c10')",
                "INSERT INTO ScanFile VALUES(7, 'old.pdf', 'content://old', '', 123)"
            ).forEach(db::execSQL)
            db.version = 1
        }
        val database = open()
        val old = database.scannerDao().allScanFiles().single()
        assertEquals(ScanFile(id = 7, fileName = "old.pdf", fileUrl = "content://old", time = 123), old)
        database.close()
    }

    @Test fun oneAndManyCanBeFiledCopiedTrashedAndRestored() = runBlocking {
        context.deleteDatabase(name)
        val database = open()
        val dao = database.scannerDao()
        val store = LibraryStore(context, database)
        val files = (1..3).map { number ->
            val file = File(DocumentStore.folder(context), "library-test-$number.txt").apply { writeText("page $number") }
            made += file
            val id = dao.insertScanFile(
                ScanFile(fileName = file.name, fileUrl = DocumentStore.uriFor(context, file).toString(), time = number.toLong())
            )
            dao.scanFile(id.toInt())!!
        }
        val folder = store.createFolder("Work", 0)
        val inner = store.createFolder("Inner", folder)

        store.move(files, inner)
        store.favorite(files, true)
        store.tag(files.take(1), "tax, Tax,home")
        assertTrue(dao.allScanFiles().all { it.folderId == inner && it.favorite })
        assertEquals("tax, home", dao.scanFile(files[0].id)!!.tags)

        assertEquals(2, store.copy(files.take(2), 0))
        val copies = dao.allScanFiles().filter { it.id !in files.map { f -> f.id } }
        copies.forEach { made += DocumentStore.fileFor(context, it.fileUrl)!! }
        assertEquals(2, made.takeLast(2).count { it.readText().startsWith("page") })

        store.lock(files.take(1), true)
        store.deleteFolder(dao.allFolders().first { it.id == folder })
        assertTrue(dao.allFolders().isEmpty())
        val trashed = dao.allScanFiles().filter { it.deletedAt > 0 }
        assertEquals(3, trashed.size)
        store.restore(trashed)
        assertTrue(dao.allScanFiles().all { it.deletedAt == 0L && it.folderId == 0 })
        assertTrue(dao.scanFile(files[0].id)!!.locked)
        assertTrue(made.all { it.exists() })

        // Only what has been in the trash for over 30 days goes for good.
        val month = 31L * 24 * 60 * 60 * 1000
        store.trash(files.take(1), System.currentTimeMillis() - month)
        store.trash(files.drop(1).take(1))
        store.purge()
        assertEquals(null, dao.scanFile(files[0].id))
        assertTrue(dao.scanFile(files[1].id) != null)
        assertFalse(made[0].exists())
        database.close()
    }
}
