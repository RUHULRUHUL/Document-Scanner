package com.bugbd.pdfocr

import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.helper.exportDocument
import com.bugbd.pdfocr.model.ScanFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Uses only files it creates itself; the app's real documents and database are not touched. */
@RunWith(AndroidJUnit4::class)
class DocumentStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun cached(name: String, text: String) = File(context.cacheDir, "store-test/$name").apply {
        parentFile?.mkdirs()
        writeText(text)
    }

    private fun entry(source: File, url: String = DocumentStore.uriFor(context, source).toString()) =
        ScanFile(fileName = source.name, fileUrl = url)

    private fun text(document: ScanFile) =
        context.contentResolver.openInputStream(document.fileUrl.toUri())!!.bufferedReader().use { it.readText() }

    @Test fun oldCacheEntriesMoveToPermanentStorageAndSurviveCacheClearing() {
        val provider = cached("test-provider.pdf", "one")
        val plain = cached("test-file.pdf", "two")
        val moved = listOf(entry(provider), entry(plain, plain.toUri().toString()))
            .map { DocumentStore.rescue(context, it)!! }
        provider.delete()
        plain.delete()
        assertEquals(listOf("one", "two"), moved.map(::text))
        moved.forEach { assertNull("moved twice", DocumentStore.rescue(context, it)) }
        moved.forEach { DocumentStore.delete(context, it.fileUrl) }
    }

    @Test fun importNeverOverwritesAndDeleteRemovesTheFile() {
        val source = cached("test-same.pdf", "content")
        val first = DocumentStore.import(context, source.toUri(), "test-same.pdf")
        val second = DocumentStore.import(context, source.toUri(), "test-same.pdf")
        assertFalse(first.path == second.path)
        DocumentStore.delete(context, DocumentStore.uriFor(context, first).toString())
        assertFalse(first.exists())
        assertTrue(second.exists())
        second.delete()
        source.delete()
    }

    @Test fun renameKeepsTheExtensionAndContent() {
        val source = cached("test-rename.txt", "words")
        val stored = DocumentStore.import(context, source.toUri(), "test-rename.txt")
        val renamed = DocumentStore.rename(context, entry(stored), "test-renamed")!!
        assertEquals("test-renamed.txt", renamed.fileName)
        assertEquals("words", text(renamed))
        DocumentStore.delete(context, renamed.fileUrl)
        source.delete()
    }

    @Test fun downloadsCopyCanBeRenamedAndDeleted() {
        val name = "test-downloads-${System.currentTimeMillis()}"
        val uri = exportDocument(context, "$name.txt", "text/plain") { it.write("kept".toByteArray()) }
        val renamed = DocumentStore.rename(context, ScanFile(fileName = "$name.txt", fileUrl = uri.toString()), "$name-new")!!
        assertEquals("$name-new.txt", renamed.fileName)
        assertEquals("kept", text(renamed))
        DocumentStore.delete(context, renamed.fileUrl)
        assertTrue(runCatching { text(renamed) }.isFailure)
    }

    @Test fun missingFileLeavesTheEntryAlone() {
        val gone = File(context.cacheDir, "store-test/test-gone.pdf")
        assertNull(DocumentStore.rescue(context, entry(gone, gone.toUri().toString())))
    }
}
