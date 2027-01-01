package com.bugbd.pdfocr.ui

import com.bugbd.pdfocr.settings.AppSettings
import androidx.activity.result.PickVisualMediaRequest
import com.bugbd.pdfocr.smart.CameraActivity
import com.bugbd.pdfocr.smart.CardSize
import com.bugbd.pdfocr.smart.SmartMode
import com.bugbd.pdfocr.smart.SmartScan
import java.io.File
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.LanguageSelectedActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.editor.EditorActivity
import com.bugbd.pdfocr.editor.Project
import com.bugbd.pdfocr.editor.launchPageScanner
import android.content.Context
import com.bugbd.pdfocr.helper.Constants
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.importer.BrowseActivity
import com.bugbd.pdfocr.importer.FileKind
import com.bugbd.pdfocr.importer.ImportActivity
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.model.ScanHistory
import com.bugbd.pdfocr.share.CodeSheet
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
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

    private val cameraLauncher = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val data = it.data ?: return@registerForActivityResult
        val shots = data.getStringArrayListExtra(CameraActivity.EXTRA_SHOTS)
        if (it.resultCode != Activity.RESULT_OK || shots.isNullOrEmpty()) return@registerForActivityResult
        // Choosing Document on the camera screen scans with the Play services scanner instead.
        if (data.getBooleanExtra(CameraActivity.EXTRA_SCANNED, false)) return@registerForActivityResult buildScanned(shots.map(Uri::parse))
        // The mode can be changed on the camera screen, so it comes back with the pictures.
        buildSmart(
            shots.map(Uri::parse),
            SmartMode.entries[data.getIntExtra(CameraActivity.EXTRA_MODE, 0)],
            CardSize.entries[data.getIntExtra(CameraActivity.EXTRA_CARD, 0)],
            data.getBooleanExtra(CameraActivity.EXTRA_VERTICAL, false),
            data.getBooleanExtra(CameraActivity.EXTRA_TWO_PAGES, true)
        )
    }

    private val collageLauncher = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(9)) {
        if (it.isNotEmpty()) buildSmart(it, SmartMode.COLLAGE)
    }

    fun smartScan(mode: SmartMode) {
        if (mode == SmartMode.COLLAGE) {
            collageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } else {
            cameraLauncher.launch(CameraActivity.intent(activity, mode))
        }
    }

    /** The scanner has already cropped and cleaned its pages, so only a look chosen in Settings is added. */
    private fun buildScanned(images: List<Uri>) = buildDraft { context ->
        val filter = AppSettings(context).scanFilter
        val project = Project.newDraft(context)
        try {
            val pages = images.map { project.copyScan(context, it) }
            project.pages.addAll(if (filter == null) pages else pages.map { it.copy(filter = filter) })
            project.persist()
            project
        } catch (e: Throwable) {
            project.delete()
            throw e
        }
    }

    private fun buildSmart(
        images: List<Uri>, mode: SmartMode, card: CardSize = CardSize.BANK_CARD, vertical: Boolean = false,
        twoPages: Boolean = true
    ) = buildDraft { context ->
        val settings = AppSettings(context)
        SmartScan.build(context, mode, images, card, settings.autoCrop, settings.scanFilter, vertical, twoPages)
    }

    private fun buildDraft(build: (Context) -> Project) {
        val context = activity.applicationContext
        activity.lifecycleScope.launch {
            onBusy(true)
            val project = withContext(Dispatchers.IO) {
                try {
                    build(context)
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                } finally {
                    File(context.cacheDir, CameraActivity.FOLDER).deleteRecursively()
                }
            }
            onBusy(false)
            if (project == null) toast(R.string.save_failed) else edit(project)
        }
    }

    private val editorLauncher = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) offerNotifications()
    }

    private val imageLauncher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val pages = GmsDocumentScanningResult.fromActivityResultIntent(it.data)?.pages ?: return@registerForActivityResult
        val time = System.currentTimeMillis()
        val name = AppSettings.scanName(AppSettings(activity).namePrefix, time, "jpeg")
        store(pages.map { it.imageUri to name }, R.string.history_scanned_image) { file ->
            Utils.saveImageToGallery(activity, file)
        }
    }

    // The system picker grants access to the chosen files only; no storage permission is needed.
    private val importLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) activity.startActivity(ImportActivity.intent(activity, uris))
    }

    private val notificationPermission =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    /** The Scan button: the app camera, opened on the mode chosen in Settings. */
    fun scanPdf() = smartScan(AppSettings(activity).scanMode ?: SmartMode.CAMERA)

    fun captureImage() = activity.launchPageScanner(imageLauncher, 10)

    fun edit(project: Project) = editorLauncher.launch(EditorActivity.intent(activity, project))

    /** Single files through Android's picker, or by looking through a folder. */
    fun importFiles() {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.tool_import)
            .setItems(arrayOf(activity.getString(R.string.choose_files), activity.getString(R.string.browse_title))) { _, which ->
                if (which == 0) importLauncher.launch(FileKind.MIME_TYPES)
                else activity.startActivity(Intent(activity, BrowseActivity::class.java))
            }
            .show()
    }

    fun readText() = activity.startActivity(Intent(activity, LanguageSelectedActivity::class.java))

    /** Any QR code or barcode. The result opens at once and stays in the scan history. */
    fun scanQr() {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(activity, options).startScan()
            .addOnSuccessListener { barcode ->
                val value = barcode.rawValue ?: return@addOnSuccessListener toast(R.string.code_unreadable)
                val format = formatName(barcode.format)
                activity.lifecycleScope.launch {
                    dao.insertScanHistory(ScanHistory(0, format, value, Utils.getCurrentTimeMills()))
                    CodeSheet(activity).show(value, format)
                }
            }
            .addOnFailureListener { toast(R.string.code_scanner_unavailable) }
    }

    private fun formatName(format: Int) = when (format) {
        Barcode.FORMAT_CODE_128 -> BarcodeFormat.CODE_128
        Barcode.FORMAT_CODE_39 -> BarcodeFormat.CODE_39
        Barcode.FORMAT_CODE_93 -> BarcodeFormat.CODE_93
        Barcode.FORMAT_CODABAR -> BarcodeFormat.CODABAR
        Barcode.FORMAT_DATA_MATRIX -> BarcodeFormat.DATA_MATRIX
        Barcode.FORMAT_EAN_13 -> BarcodeFormat.EAN_13
        Barcode.FORMAT_EAN_8 -> BarcodeFormat.EAN_8
        Barcode.FORMAT_ITF -> BarcodeFormat.ITF
        Barcode.FORMAT_PDF417 -> BarcodeFormat.PDF_417
        Barcode.FORMAT_UPC_A -> BarcodeFormat.UPC_A
        Barcode.FORMAT_UPC_E -> BarcodeFormat.UPC_E
        Barcode.FORMAT_AZTEC -> BarcodeFormat.AZTEC
        else -> BarcodeFormat.QR_CODE
    }.name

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
