package com.bugbd.pdfocr.ui

import android.content.Context
import android.provider.Settings
import androidx.core.net.toUri
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.model.ScanFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The listed documents that can actually be read, with their total size. */
data class Library(
    val listed: List<ScanFile>,
    val bytes: Long,
    val unreadable: Int,
    val sizes: Map<Int, Long> = emptyMap()
) {
    companion object {
        suspend fun read(context: Context, all: List<ScanFile>): Library = withContext(Dispatchers.IO) {
            var bytes = 0L
            val sizes = mutableMapOf<Int, Long>()
            val readable = all.filter { document ->
                val size = runCatching { Utils.getPdfFileSizeFromUri(context, document.fileUrl.toUri()) }.getOrDefault(0L)
                bytes += size.coerceAtLeast(0)
                sizes[document.id] = size
                size > 0
            }
            Library(readable, bytes, all.size - readable.size, sizes)
        }
    }
}

/** False when the user has turned animations off in Android's settings. */
fun motionAllowed(context: Context) =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
