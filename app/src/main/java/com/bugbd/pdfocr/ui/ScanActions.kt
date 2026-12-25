package com.bugbd.pdfocr.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.LanguageSelectedActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.ScanDetailsActivity
import com.bugbd.pdfocr.helper.Constants
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.helper.getBarCodeFormat
import com.bugbd.pdfocr.helper.getBarcodeResult
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.model.ScanHistory
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Everything that creates a document, shared by the Scan button, Home and Tools.
 * Must be constructed while the activity is being created, because it registers result launchers.
 */
class ScanActions(private val activity: ComponentActivity, private val onBusy: (Boolean) -> Unit) {
    private val dao by lazy { ScannerDB.getInstance(activity).scannerDao() }

    private val pdfLauncher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val pdf = GmsDocumentScanningResult.fromActivityResultIntent(it.data)?.pdf ?: return@registerForActivityResult
        store(listOf(pdf.uri to "PDF_${System.currentTimeMillis()}.pdf"), R.string.history_scanned_pdf) { file ->
            Utils.savePdfToGallery(activity, file)
        }
    }

    private val imageLauncher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val pages = GmsDocumentScanningResult.fromActivityResultIntent(it.data)?.pages ?: return@registerForActivityResult
        val time = System.currentTimeMillis()
        store(pages.mapIndexed { i, page -> page.imageUri to "IMG_${time}_${i + 1}.jpeg" }, R.string.history_scanned_image) { file ->
            Utils.saveImageToGallery(activity, file)
        }
    }

    // The system picker grants access to the chosen files only; no storage permission is needed.
    private val importLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) store(uris.map { it to importName(it) }, R.string.history_imported) {}
    }

    private val notificationPermission =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun scanPdf() = startScanner(GmsDocumentScannerOptions.RESULT_FORMAT_PDF, null)

    fun captureImage() = startScanner(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG, 10)

    fun importFiles() = importLauncher.launch(arrayOf("application/pdf", "image/jpeg", "image/png"))

    fun readText() = activity.startActivity(Intent(activity, LanguageSelectedActivity::class.java))

    fun scanQr() {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE, Barcode.FORMAT_AZTEC)
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(activity, options).startScan()
            .addOnSuccessListener { barcode ->
                activity.lifecycleScope.launch {
                    val format = getBarCodeFormat(barcode.valueType, barcode)
                    val value = getBarcodeResult(barcode.valueType, barcode)
                    dao.insertScanHistory(ScanHistory(0, format, value, Utils.getCurrentTimeMills()))
                    activity.startActivity(
                        Intent(activity, ScanDetailsActivity::class.java)
                            .putExtra(ScanDetailsActivity.EXTRA_TEXT, value)
                    )
                }
            }
            .addOnFailureListener { toast(R.string.scanner_unavailable) }
    }

    private fun startScanner(format: Int, pageLimit: Int?) {
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setResultFormats(format)
            .setGalleryImportAllowed(true)
        pageLimit?.let { options.setPageLimit(it) }
        val launcher = if (format == GmsDocumentScannerOptions.RESULT_FORMAT_PDF) pdfLauncher else imageLauncher
        onBusy(true)
        GmsDocumentScanning.getClient(options.build()).getStartScanIntent(activity)
            .addOnSuccessListener { launcher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { toast(R.string.scanner_unavailable) }
            .addOnCompleteListener { onBusy(false) }
    }

    private fun importName(uri: Uri): String {
        val shown = runCatching {
            activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        // The name comes from another app, so it must not be able to point outside our folder.
        val name = shown?.substringAfterLast('/')?.trim()?.trimStart('.').orEmpty().take(100)
        val extension = when (activity.contentResolver.getType(uri)) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            else -> "pdf"
        }
        val base = name.substringBeforeLast('.').ifEmpty { "Import_${System.currentTimeMillis()}" }
        return "$base.$extension"
    }

    /** Copies new files into permanent storage, then lists them. One bad file does not stop the rest. */
    private fun store(sources: List<Pair<Uri, String>>, description: Int, export: (java.io.File) -> Unit) {
        val context = activity.applicationContext
        activity.lifecycleScope.launch {
            onBusy(true)
            var failed = 0
            try {
                for ((source, name) in sources) {
                    try {
                        val file = withContext(Dispatchers.IO) { DocumentStore.import(context, source, name) }
                        val time = Utils.getCurrentTimeMills()
                        dao.insertScanFile(
                            ScanFile(fileName = file.name, fileUrl = DocumentStore.uriFor(context, file).toString(), time = time)
                        )
                        dao.insertScanHistory(
                            ScanHistory(title = file.name, description = activity.getString(description), time = time)
                        )
                        export(file)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed++
                    }
                }
            } finally {
                onBusy(false)
            }
            if (failed > 0) toast(R.string.save_failed)
            if (failed < sources.size) offerNotifications()
        }
    }

    /** Asked once, after the first saved document, with the reason shown before the system prompt. */
    private fun offerNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val preferences = PreferenceManager(activity)
        if (preferences.get(Constants.askedNotifications, false, Boolean::class)) return
        preferences.set(Constants.askedNotifications, true)
        if (Utils.notificationPermissionCheck(activity)) return
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.notifications_title)
            .setMessage(R.string.notifications_reason)
            .setPositiveButton(R.string.allow) { _, _ ->
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    private fun toast(message: Int) = Utils.showToast(activity, activity.getString(message))
}
