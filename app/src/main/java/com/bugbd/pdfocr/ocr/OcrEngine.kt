package com.bugbd.pdfocr.ocr

import android.content.Context
import android.graphics.Bitmap
import com.bugbd.pdfocr.convert.Box
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable

class ModelUnavailableException : Exception("OCR model unavailable")

/** On-device recognition. Pages never leave the phone; only the model itself is downloaded once. */
class OcrEngine(private val context: Context, languages: Collection<OcrLanguage>) : Closeable {

    private val recognizers: List<TextRecognizer> = scriptsFor(languages).map(::createRecognizer)

    /** Makes sure Google Play services has the models, downloading them if needed. */
    suspend fun prepare(onDownloading: () -> Unit) {
        try {
            val client = ModuleInstall.getClient(context)
            val modules = recognizers.toTypedArray()
            suspend fun available() = client.areModulesAvailable(*modules).await().areModulesAvailable()
            if (available()) return
            onDownloading()
            val request = ModuleInstallRequest.newBuilder()
            modules.forEach { request.addApi(it) }
            client.installModules(request.build()).await()
            withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
                while (!available()) delay(1000)
            } ?: throw ModelUnavailableException()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ModelUnavailableException) {
            throw e
        } catch (e: Exception) {
            // Some Play services builds do not offer the install API although the models work.
            // Carry on: recognition itself reports a model that is really missing.
        }
    }

    suspend fun recognize(bitmap: Bitmap): List<OcrLine> {
        val image = InputImage.fromBitmap(bitmap, 0)
        return OcrLayout.merge(recognizers.map { toLines(it.process(image).await()) })
    }

    /** Single words with their places, for rebuilding paragraphs and tables. */
    suspend fun words(bitmap: Bitmap): List<Box> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val found = recognizers.map { recognizer ->
            recognizer.process(image).await().textBlocks.flatMap { it.lines }.flatMap { it.elements }
        }
        // With several models, the one that is surest of the page is used.
        return found.maxByOrNull { words -> words.sumOf { (it.confidence * it.text.length).toDouble() } }
            .orEmpty().mapNotNull { word ->
                val box = word.boundingBox ?: return@mapNotNull null
                Box(word.text, box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
            }
    }

    private fun toLines(text: Text): List<OcrLine> =
        text.textBlocks.flatMapIndexed { blockIndex, block ->
            block.lines.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                OcrLine(line.text, box.left, box.top, box.right, box.bottom, line.confidence, blockIndex)
            }
        }

    private fun createRecognizer(script: OcrScript): TextRecognizer = TextRecognition.getClient(
        when (script) {
            OcrScript.LATIN -> TextRecognizerOptions.DEFAULT_OPTIONS
            OcrScript.CHINESE -> ChineseTextRecognizerOptions.Builder().build()
            OcrScript.DEVANAGARI -> DevanagariTextRecognizerOptions.Builder().build()
            OcrScript.JAPANESE -> JapaneseTextRecognizerOptions.Builder().build()
            OcrScript.KOREAN -> KoreanTextRecognizerOptions.Builder().build()
        }
    )

    override fun close() = recognizers.forEach { it.close() }

    private companion object {
        const val DOWNLOAD_TIMEOUT_MS = 90_000L
    }
}
