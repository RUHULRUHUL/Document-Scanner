package com.bugbd.pdfocr.library

import android.content.Context
import androidx.core.net.toUri
import com.bugbd.pdfocr.convert.Ooxml
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.ocr.OcrEngine
import com.bugbd.pdfocr.ocr.OcrLanguage
import com.bugbd.pdfocr.ocr.OcrLayout
import com.bugbd.pdfocr.ocr.openPageSource
import com.bugbd.pdfocr.ui.Category
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Reads the words inside documents, on the phone, so that search can find them. */
object TextIndex {
    private const val MAX_PAGES = 20
    private const val MAX_CHARS = 20_000
    private val running = Mutex()

    /** Reads what has not been read yet. Stopping half way is fine; the rest is read next time. */
    suspend fun update(context: Context) = withContext(Dispatchers.Default) {
        running.withLock {
            val dao = ScannerDB.getInstance(context).scannerDao()
            val waiting = dao.filesWithoutText()
            if (waiting.isEmpty()) return@withLock
            engine(context).use { engine ->
                engine.prepare {}
                for (document in waiting) {
                    coroutineContext.ensureActive()
                    try {
                        dao.setText(document.id, read(context, engine, document))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: java.io.IOException) {
                        dao.setText(document.id, "")
                    } catch (e: SecurityException) {
                        dao.setText(document.id, "")
                    } catch (e: Exception) {
                        // Most likely the model is not downloaded yet: try again another time.
                    }
                }
            }
        }
    }

    /** Bangla's model also reads English; the languages last used for OCR are added. */
    fun engine(context: Context): OcrEngine {
        val chosen = context.getSharedPreferences("ocr", Context.MODE_PRIVATE).getStringSet("languages", null)
            .orEmpty().mapNotNull { name -> OcrLanguage.entries.find { it.name == name } }
        return OcrEngine(context, (chosen + OcrLanguage.BANGLA).distinct())
    }

    private suspend fun read(context: Context, engine: OcrEngine, document: ScanFile): String {
        val uri = document.fileUrl.toUri()
        if (Category.of(document.fileName, document.fileUrl) == Category.TEXT) {
            val input = context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Cannot open")
            return input.bufferedReader().use { reader ->
                val buffer = CharArray(MAX_CHARS)
                val length = reader.read(buffer)
                if (length > 0) String(buffer, 0, length) else ""
            }
        }
        if (Category.of(document.fileName, document.fileUrl) == Category.OFFICE) {
            val file = DocumentStore.fileFor(context, document.fileUrl) ?: return ""
            return runCatching { Ooxml.text(file, document.fileName.substringAfterLast('.')) }.getOrDefault("").take(MAX_CHARS)
        }
        val text = StringBuilder()
        openPageSource(context.contentResolver, uri).use { source ->
            for (index in 0 until minOf(source.pageCount, MAX_PAGES)) {
                coroutineContext.ensureActive()
                val page = source.load(index)
                try {
                    text.appendLine(OcrLayout.toText(engine.recognize(page.bitmap)))
                } finally {
                    page.bitmap.recycle()
                }
                if (text.length >= MAX_CHARS) break
            }
        }
        return text.toString().take(MAX_CHARS)
    }
}
