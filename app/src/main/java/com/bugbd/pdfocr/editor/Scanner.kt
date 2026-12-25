package com.bugbd.pdfocr.editor

import android.app.Activity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.helper.Utils
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning

const val MAX_PAGES_PER_SCAN = 50

/** Opens the Play services scanner for page images, which are then edited in this app. */
fun Activity.launchPageScanner(launcher: ActivityResultLauncher<IntentSenderRequest>, pageLimit: Int, onUnavailable: (() -> Unit)? = null) {
    val options = GmsDocumentScannerOptions.Builder()
        .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
        .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
        .setGalleryImportAllowed(true)
        .setPageLimit(pageLimit)
        .build()
    GmsDocumentScanning.getClient(options).getStartScanIntent(this)
        .addOnSuccessListener { launcher.launch(IntentSenderRequest.Builder(it).build()) }
        .addOnFailureListener {
            onUnavailable?.invoke() ?: Utils.showToast(this, getString(R.string.scanner_unavailable))
        }
}
