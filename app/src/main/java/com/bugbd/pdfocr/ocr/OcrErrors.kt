package com.bugbd.pdfocr.ocr

import com.bugbd.pdfocr.R
import com.google.mlkit.common.MlKitException
import java.io.FileNotFoundException
import java.io.IOException

/** User-facing explanation of why recognition failed, as a string resource so it is translated. */
fun ocrErrorRes(error: Throwable): Int = when {
    error is ModelUnavailableException ||
        (error is MlKitException && error.errorCode == MlKitException.UNAVAILABLE) -> R.string.error_model_unavailable
    error is OutOfMemoryError -> R.string.error_memory
    error.message?.contains("ENOSPC") == true -> R.string.error_storage
    error is SecurityException -> R.string.error_protected
    error is FileNotFoundException -> R.string.error_not_found
    error is IOException -> R.string.error_unreadable
    else -> R.string.error_ocr
}
