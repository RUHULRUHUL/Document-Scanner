package com.bugbd.pdfocr

import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.importer.Entry
import com.bugbd.pdfocr.importer.EntrySort
import com.bugbd.pdfocr.importer.ImportStatus
import com.bugbd.pdfocr.importer.Imports
import com.bugbd.pdfocr.importer.arrange
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ImportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val work = File(context.cacheDir, "import-test").apply { mkdirs() }

    @After fun clean() {
        work.deleteRecursively()
    }

    private fun source(name: String, write: (File) -> Unit) = File(work, name).also(write)

    @Test fun eachFileIsCheckedForWhatItReallyIs() = runBlocking {
        val bitmap = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888)
        val picture = source("photo.pdf") { file ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val pdf = source("two.pdf") { file ->
            val document = PdfDocument()
            repeat(2) { document.finishPage(document.startPage(PdfDocument.PageInfo.Builder(100, 100, it + 1).create())) }
            file.outputStream().use { document.writeTo(it) }
            document.close()
        }
        val broken = source("broken.pdf") { it.writeText("%PDF-1.4 cut off") }
        val other = source("notes.pdf") { it.writeText("just words") }
        val empty = source("empty.jpg") { it.writeText("") }
        val again = source("copy.pdf") { pdf.copyTo(it, overwrite = true) }

        val existing = Imports.Existing(emptyMap())
        val results = listOf(picture, pdf, broken, other, empty, again).mapIndexed { index, file ->
            Imports.inspect(context, Uri.fromFile(file), File(work, "session"), index, existing)
        }
        assertEquals(
            listOf(
                ImportStatus.READY, ImportStatus.READY, ImportStatus.DAMAGED, ImportStatus.UNSUPPORTED,
                ImportStatus.DAMAGED, ImportStatus.DUPLICATE
            ),
            results.map { it.status }
        )
        assertEquals("photo.png", results[0].name)
        assertEquals(2, results[1].pages)
        assertFalse(results[2].usable)
        assertTrue(results[5].usable)
    }

    @Test fun ownStorageAndPlainPathsAreNotAccepted() {
        assertFalse(Imports.accepts(context, Uri.parse("file:///data/data/x/databases/db")))
        assertFalse(Imports.accepts(context, Uri.parse("content://${context.packageName}.provider/files/documents/a.pdf")))
        assertTrue(Imports.accepts(context, Uri.parse("content://com.android.providers.downloads.documents/document/1")))
    }

    @Test fun foldersComeFirstThenTheChosenOrder() {
        fun entry(name: String, mime: String = "application/pdf", size: Long = 0, modified: Long = 0) =
            Entry(uri = android.net.Uri.EMPTY, id = name, name = name, mime = mime, size = size, modified = modified, thumbnail = false)
        val list = listOf(entry("b.pdf", size = 9, modified = 1), entry("A.pdf", size = 1, modified = 2),
            entry("zeta", mime = android.provider.DocumentsContract.Document.MIME_TYPE_DIR))
        assertEquals(listOf("zeta", "A.pdf", "b.pdf"), arrange(list, "", EntrySort.NAME).map { it.name })
        assertEquals(listOf("zeta", "b.pdf", "A.pdf"), arrange(list, "", EntrySort.SIZE).map { it.name })
        assertEquals(listOf("b.pdf"), arrange(list, " B ", EntrySort.NEWEST).map { it.name })
    }
}
