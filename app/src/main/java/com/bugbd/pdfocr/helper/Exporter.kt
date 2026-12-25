package com.bugbd.pdfocr.helper

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import com.bugbd.pdfocr.R
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Saves a new document without needing storage permission: Downloads/<app name> on Android 10+,
 * the app's own documents folder on older versions. Returns a content URI.
 */
fun exportDocument(context: Context, fileName: String, mimeType: String, write: (OutputStream) -> Unit): Uri {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        return exportToDownloads(context, fileName, mimeType, write)
    }
    val folder = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
    val file = File(folder, fileName)
    try {
        file.outputStream().use(write)
    } catch (e: Exception) {
        file.delete()
        throw e
    }
    return FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun exportToDownloads(context: Context, fileName: String, mimeType: String, write: (OutputStream) -> Unit): Uri {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/${context.getString(R.string.app_name)}")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("Could not create the file")
    try {
        resolver.openOutputStream(uri)?.use(write) ?: throw IOException("Could not write the file")
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
    return uri
}

fun mimeTypeFor(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
    "txt" -> "text/plain"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    "webp" -> "image/webp"
    else -> "application/pdf"
}
