package com.bugbd.pdfocr.editor

import android.app.Activity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.helper.Utils
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning

const val MAX_PAGES_PER_SCAN = 50

/**
 * Opens the Play services scanner for page images, which are then edited in this app.
 * [beforeOpen] runs once the scanner is certain to open.
 */
fun Activity.launchPageScanner(
    launcher: ActivityResultLauncher<IntentSenderRequest>, pageLimit: Int,
    beforeOpen: () -> Unit = {},
    onUnavailable: () -> Unit = { Utils.showToast(this, getString(R.string.scanner_unavailable)) }
) {
    val options = GmsDocumentScannerOptions.Builder()
        .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
        .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
        .setGalleryImportAllowed(true)
        .setPageLimit(pageLimit)
        .build()
    GmsDocumentScanning.getClient(options).getStartScanIntent(this)
        // The answer can arrive after the screen that asked has closed.
        .addOnSuccessListener {
            if (!isFinishing && !isDestroyed) {
                beforeOpen()
                launcher.launch(IntentSenderRequest.Builder(it).build())
            }
        }
        .addOnFailureListener { if (!isFinishing && !isDestroyed) onUnavailable() }
}
