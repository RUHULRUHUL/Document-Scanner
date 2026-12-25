package com.bugbd.pdfocr.ocr

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlin.coroutines.coroutineContext

/** Translation on the phone with ML Kit. Each language is downloaded once; the text is never sent anywhere. */
object Translator {
    val LANGUAGES = listOf("en", "bn", "ar", "hi", "ur", "zh", "ja", "ko", "mr", "es", "fr", "de")

    /** A starting suggestion from the script the text is mostly written in. */
    fun guess(text: String): String {
        val counts = text.filter(Char::isLetter).groupingBy {
            when (it.code) {
                in 0x0980..0x09FF -> "bn"
                in 0x0900..0x097F -> "hi"
                in 0x0600..0x06FF -> "ar"
                in 0x3040..0x30FF -> "ja"
                in 0x4E00..0x9FFF -> "zh"
                in 0xAC00..0xD7AF -> "ko"
                else -> "en"
            }
        }.eachCount()
        // Japanese mixes its own letters with Chinese characters.
        if ((counts["ja"] ?: 0) > 0 && (counts["zh"] ?: 0) > 0) return "ja"
        return counts.maxByOrNull { it.value }?.key ?: "en"
    }

    /** Translates line by line, so lines, paragraphs and page marks stay where they were. */
    suspend fun translate(text: String, from: String, to: String, onTranslating: () -> Unit): String {
        val client = Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build()
        )
        try {
            client.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            onTranslating()
            return text.lines().map { line ->
                coroutineContext.ensureActive()
                if (line.none(Char::isLetter) || line.startsWith("--- Page")) line else client.translate(line).await()
            }.joinToString("\n")
        } finally {
            client.close()
        }
    }
}
