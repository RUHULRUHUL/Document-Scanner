package com.bugbd.pdfocr.ocr

import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import com.bugbd.pdfocr.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

data class OcrProgress(
    val file: Int,
    val fileCount: Int,
    val page: Int,
    val pageCount: Int,
    val downloadingModel: Boolean = false
)

/** [directory] holds [OcrProcessor.TEXT_FILE] and [OcrProcessor.PDF_FILE] in private cache storage. */
data class OcrResult(val directory: File, val pageCount: Int, val problems: List<String>)

class NoTextException : Exception("No text found")

class OcrFailedException(val problems: List<String>) : Exception("Every page failed")

object OcrProcessor {
    const val TEXT_FILE = "text.txt"
    const val PDF_FILE = "searchable.pdf"
    const val SESSION_ROOT = "ocr"

    /** Recognizes every page of every input. A bad file or page is reported and the rest continue. */
    suspend fun run(
        context: Context,
        inputs: List<Uri>,
        languages: Collection<OcrLanguage>,
        onProgress: (OcrProgress) -> Unit
    ): OcrResult = withContext(Dispatchers.Default) {
        val root = File(context.cacheDir, SESSION_ROOT)
        root.deleteRecursively() // earlier results hold document contents; keep only the newest
        val directory = File(root, System.currentTimeMillis().toString()).apply { mkdirs() }
        var completed = false
        try {
            val pageTexts = mutableListOf<String>()
            val problems = mutableListOf<String>()
            OcrEngine(context, languages).use { engine ->
                engine.prepare { onProgress(OcrProgress(1, inputs.size, 0, 0, downloadingModel = true)) }
                File(directory, PDF_FILE).outputStream().buffered().use { stream ->
                    val pdf = SearchablePdfWriter(stream)
                    inputs.forEachIndexed { fileIndex, uri ->
                        val text = ContextCompat.getContextForLanguage(context)
                        val label = if (inputs.size > 1) text.getString(R.string.problem_file_number, fileIndex + 1)
                        else text.getString(R.string.problem_file)
                        try {
                            openPageSource(context.contentResolver, uri).use { source ->
                                for (pageIndex in 0 until source.pageCount) {
                                    coroutineContext.ensureActive()
                                    onProgress(OcrProgress(fileIndex + 1, inputs.size, pageIndex + 1, source.pageCount))
                                    try {
                                        val page = source.load(pageIndex)
                                        try {
                                            val lines = engine.recognize(page.bitmap)
                                            pdf.addPage(page.bitmap, page.widthPt, page.heightPt, OcrLayout.ordered(lines))
                                            pageTexts += OcrLayout.toText(lines)
                                        } finally {
                                            page.bitmap.recycle()
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Throwable) {
                                        problems += text.getString(R.string.problem_page, label, pageIndex + 1, text.getString(ocrErrorRes(e)))
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            problems += "$label: ${text.getString(ocrErrorRes(e))}"
                        }
                    }
                    if (pageTexts.isEmpty()) throw OcrFailedException(problems)
                    if (pageTexts.all { it.isEmpty() }) throw NoTextException()
                    File(directory, TEXT_FILE).writeText(joinPages(pageTexts))
                    pdf.finish()
                }
            }
            completed = true
            OcrResult(directory, pageTexts.size, problems)
        } finally {
            if (!completed) directory.deleteRecursively()
        }
    }

    fun joinPages(pages: List<String>): String =
        if (pages.size == 1) pages[0]
        else pages.mapIndexed { i, text -> "--- Page ${i + 1} ---\n$text" }.joinToString("\n\n")
}
