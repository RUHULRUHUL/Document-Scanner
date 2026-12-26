package com.bugbd.pdfocr.settings

import android.content.Context
import com.bugbd.pdfocr.editor.EXPORT_SIDE
import com.bugbd.pdfocr.editor.Filter
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.ocr.OcrLanguage
import com.bugbd.pdfocr.pdf.Compression
import com.bugbd.pdfocr.pdf.PaperSize
import com.bugbd.pdfocr.smart.SmartMode
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TextSize(val scale: Float) { SMALL(0.9f), NORMAL(1f), LARGE(1.15f), LARGEST(1.3f) }

/** How large and how finely the pages of a saved scan are stored. */
enum class ImageQuality(val side: Int, val jpeg: Int) { SMALL(1600, 70), STANDARD(EXPORT_SIDE, 85), BEST(3300, 95) }

/** What the user chose in Settings. A choice that was never made keeps the app's usual behaviour. */
class AppSettings(context: Context) {
    private val preferences = PreferenceManager(context)
    private val ocr = context.getSharedPreferences("ocr", Context.MODE_PRIVATE)

    private fun text(key: String) = preferences.get(key, "", String::class)

    private inline fun <reified T : Enum<T>> choice(key: String) = enumValues<T>().firstOrNull { it.name == text(key) }

    var textSize: TextSize
        get() = choice<TextSize>(TEXT_SIZE) ?: TextSize.NORMAL
        set(value) = preferences.set(TEXT_SIZE, value.name)

    /** What the Scan button opens; null is the document scanner. */
    var scanMode: SmartMode?
        get() = choice<SmartMode>(SCAN_MODE)
        set(value) = preferences.set(SCAN_MODE, value?.name.orEmpty())

    /** The look of new pages from the document scanner and the plain camera; null leaves them as taken. */
    var scanFilter: Filter?
        get() = choice<Filter>(SCAN_FILTER)
        set(value) = preferences.set(SCAN_FILTER, value?.name.orEmpty())

    var imageQuality: ImageQuality
        get() = choice<ImageQuality>(IMAGE_QUALITY) ?: ImageQuality.STANDARD
        set(value) = preferences.set(IMAGE_QUALITY, value.name)

    var autoCapture: Boolean
        get() = preferences.get(AUTO_CAPTURE, true, Boolean::class)
        set(value) = preferences.set(AUTO_CAPTURE, value)

    var autoCrop: Boolean
        get() = preferences.get(AUTO_CROP, true, Boolean::class)
        set(value) = preferences.set(AUTO_CROP, value)

    /** The words new scans are named with, before the date. */
    var namePrefix: String
        get() = text(NAME_PREFIX).ifBlank { DEFAULT_PREFIX }
        set(value) = preferences.set(NAME_PREFIX, value.trim())

    var pageSize: PaperSize
        get() = choice<PaperSize>(PAGE_SIZE) ?: PaperSize.A4
        set(value) = preferences.set(PAGE_SIZE, value.name)

    var compression: Compression
        get() = choice<Compression>(COMPRESSION) ?: Compression.BALANCED
        set(value) = preferences.set(COMPRESSION, value.name)

    /** Days a document stays in the Trash; 0 keeps it until the user empties the Trash. */
    var trashDays: Int
        get() = preferences.get(TRASH_DAYS, DEFAULT_TRASH_DAYS, Int::class)
        set(value) = preferences.set(TRASH_DAYS, value)

    /** Kept where the text reading screen keeps them, so both always agree. */
    var ocrLanguages: Set<OcrLanguage>
        get() = ocr.getStringSet("languages", null).orEmpty()
            .mapNotNull { name -> OcrLanguage.entries.find { it.name == name } }.toSet()
            .ifEmpty { setOf(OcrLanguage.ENGLISH) }
        set(value) = ocr.edit().putStringSet("languages", value.map { it.name }.toSet()).apply()

    /** A readable, unused file for a new scan. */
    fun newScanFile(context: Context, extension: String): File =
        DocumentStore.newFile(context, scanName(namePrefix, System.currentTimeMillis(), extension))

    companion object {
        const val DEFAULT_PREFIX = "Scan"
        const val DEFAULT_TRASH_DAYS = 30
        const val AUTO_CAPTURE = "auto_capture"
        private const val TEXT_SIZE = "text_size"
        private const val SCAN_MODE = "scan_mode"
        private const val SCAN_FILTER = "scan_filter"
        private const val IMAGE_QUALITY = "image_quality"
        private const val AUTO_CROP = "auto_crop"
        private const val NAME_PREFIX = "name_prefix"
        private const val PAGE_SIZE = "pdf_page"
        private const val COMPRESSION = "pdf_compression"
        private const val TRASH_DAYS = "trash_days"

        /** Dots, not colons: a colon is not allowed in a file name. */
        fun scanName(prefix: String, time: Long, extension: String): String =
            "$prefix ${SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date(time))}.$extension"
    }
}
