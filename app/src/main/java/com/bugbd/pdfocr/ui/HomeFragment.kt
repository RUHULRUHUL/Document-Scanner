package com.bugbd.pdfocr.ui

import android.Manifest
import android.annotation.SuppressLint
import android.net.Uri
import android.os.Build
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bugbd.pdfocr.LanguageSelectedActivity
import com.bugbd.pdfocr.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import com.bugbd.pdfocr.ScanDetailsActivity
import com.bugbd.pdfocr.adapter.PdfAdapter
import com.bugbd.pdfocr.adapter.ScanAdapter
import com.bugbd.pdfocr.bottom_sheet.BottomSheetForImage
import com.bugbd.pdfocr.bottom_sheet.MyBottomSheetFragment
import com.bugbd.pdfocr.local_bd.ScannerDB as LocalScannerDB
import com.bugbd.pdfocr.local_bd.PreferenceManager
import com.bugbd.pdfocr.databinding.FragmentHomeBinding
import com.bugbd.pdfocr.helper.Constants
import com.bugbd.pdfocr.helper.*
import com.bugbd.pdfocr.helper.Utils.Companion.saveImageToGallery
import com.bugbd.pdfocr.helper.Utils.Companion.shareImage
import com.bugbd.pdfocr.helper.Utils.Companion.showRenameDialog
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.model.ScanHistory
import com.bugbd.pdfocr.model.scanItems
import com.bumptech.glide.Glide
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import io.getstream.photoview.dialog.PhotoViewDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class HomeFragment : Fragment() {
    lateinit var binding: FragmentHomeBinding
    lateinit var preferenceManager: PreferenceManager
    lateinit var pdfAdapter: PdfAdapter
    lateinit var scannerDB: LocalScannerDB

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    lateinit var scannerLauncher: ActivityResultLauncher<IntentSenderRequest>
    lateinit var imageCaptureLauncher: ActivityResultLauncher<IntentSenderRequest>

    lateinit var options: GmsDocumentScannerOptions.Builder
    lateinit var imageCaptureOptions: GmsDocumentScannerOptions.Builder
    lateinit var optionCardScan: GmsDocumentScannerOptions.Builder

    private companion object {
        const val MAX_EDITABLE_CHARS = 200_000
    }

    private val barCodeOptions = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(
            Barcode.FORMAT_QR_CODE,
            Barcode.FORMAT_AZTEC)
        .enableAutoZoom()
        .build()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {

        binding = FragmentHomeBinding.inflate(layoutInflater)
        preferenceManager = PreferenceManager(requireContext())
        scannerDB = LocalScannerDB.getInstance(requireContext())
        initView()
        clickEvent()
        scanAdapter()
        pdfAdapter()
        if (preferenceManager.get(Constants.isFirstTimeAutoCameraOpen, true, Boolean::class)){
            preferenceManager.set(Constants.isFirstTimeAutoCameraOpen, false)
            openCamera()
        }
        return binding.root
    }

    private fun clickEvent() {
        binding.fabStartScan.setOnClickListener {
            openCamera()
        }
    }

    @SuppressLint("SetTextI18n")
    private fun initView() {
        val calendar = java.util.Calendar.getInstance()
        val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
        binding.tvGreeting.setText(
            when (hour) {
                in 0..11 -> R.string.good_morning
                in 12..15 -> R.string.good_afternoon
                in 16..20 -> R.string.good_evening
                else -> R.string.good_night
            }
        )

        scannerLauncher =
            registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
                documentHandleActivityResult(result)
            }

        imageCaptureLauncher =
            registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
                imageCaptureActivityResult(result)
            }

        try {
            options = GmsDocumentScannerOptions.Builder()
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
                .setGalleryImportAllowed(true)

            imageCaptureOptions = GmsDocumentScannerOptions.Builder()
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setGalleryImportAllowed(true)
                .setPageLimit(10)

            optionCardScan = GmsDocumentScannerOptions.Builder()
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_BASE_WITH_FILTER)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
                .setGalleryImportAllowed(true)
                .setPageLimit(2)
        } catch (e: Exception) {
            Utils.showToast(requireContext(), getString(R.string.something_wrong))
            e.printStackTrace()
        }

    }

    private fun openCamera() {
        val scanner = GmsDocumentScanning.getClient(options.build())
        scanner.getStartScanIntent(requireActivity())
            .addOnSuccessListener { intentSender ->
                scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener {
                it.printStackTrace()
            }
    }

    private fun openCameraForCaptureImage() {
        val scanner = GmsDocumentScanning.getClient(imageCaptureOptions.build())
        scanner.getStartScanIntent(requireActivity())
            .addOnSuccessListener { intentSender ->
                imageCaptureLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener {
                it.printStackTrace()
            }
    }

    private fun openCameraForIdCardScan() {
        val scanner = GmsDocumentScanning.getClient(optionCardScan.build())
        scanner.getStartScanIntent(requireActivity())
            .addOnSuccessListener { intentSender ->
                scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener {
                it.printStackTrace()
            }
    }

    private fun documentHandleActivityResult(result: ActivityResult) {
        try {
            val resultCode = result.resultCode
            val data = result.data
            if (resultCode == android.app.Activity.RESULT_OK) {
                val resultData = com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(data)
                resultData?.pdf?.let { pdf ->
                    keepScan(pdf.uri, "PDF_${System.currentTimeMillis()}.pdf", R.string.history_scanned_pdf) {
                        Utils.savePdfToGallery(requireContext(), it)
                    }
                }
            }
        } catch (e: Exception) {
            Utils.showToast(requireContext(), getString(R.string.something_wrong))
            e.printStackTrace()
        }
    }

    private fun imageCaptureActivityResult(result: ActivityResult) {
        try {
            val resultCode = result.resultCode
            val data = result.data
            if (resultCode == android.app.Activity.RESULT_OK) {
                val resultData = com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(data)
                resultData?.pages?.let { pages ->
                    pages.forEachIndexed { index, page ->
                        keepScan(page.imageUri, "IMG_${System.currentTimeMillis()}_${index + 1}.jpeg", R.string.history_scanned_image) {
                            Utils.saveImageToGallery(requireContext(), it)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Utils.showToast(requireContext(), getString(R.string.something_wrong))
            e.printStackTrace()
        }
    }


    /** Copies a new scan out of the temporary cache into permanent storage before listing it. */
    private fun keepScan(source: Uri, name: String, description: Int, export: (File) -> Unit) {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { DocumentStore.import(context, source, name) }
                val time = Utils.getCurrentTimeMills()
                scannerDB.scannerDao().insertScanFile(
                    ScanFile(fileName = file.name, fileUrl = DocumentStore.uriFor(context, file).toString(), time = time)
                )
                scannerDB.scannerDao().insertScanHistory(
                    ScanHistory(title = file.name, description = context.getString(description), time = time)
                )
                export(file)
                offerNotifications()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Utils.showToast(requireContext(), getString(R.string.save_failed))
            }
        }
    }

    /** Asked once, after the first saved document, with the reason shown before the system prompt. */
    private fun offerNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (preferenceManager.get(Constants.askedNotifications, false, Boolean::class)) return
        preferenceManager.set(Constants.askedNotifications, true)
        if (Utils.notificationPermissionCheck(requireContext())) return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.notifications_title)
            .setMessage(R.string.notifications_reason)
            .setPositiveButton(R.string.allow) { _, _ ->
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    private fun confirmDelete(document: ScanFile) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete_title)
            .setMessage(getString(R.string.delete_message, document.fileName))
            .setPositiveButton(R.string.delete) { _, _ ->
                val context = requireContext().applicationContext
                viewLifecycleOwner.lifecycleScope.launch {
                    withContext(Dispatchers.IO) { DocumentStore.delete(context, document.fileUrl) }
                    scannerDB.scannerDao().deleteFile(document)
                    Utils.showToast(requireContext(), getString(R.string.deleted, document.fileName))
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun scanAdapter() {
        val adapter = ScanAdapter(scanItems, requireContext()) { selectedItem ->
            when (selectedItem.id) {
                0 -> {
                    openCamera()
                }
                1 -> {
                    openCameraForCaptureImage()
                }
                2 -> {
                     startActivity(Intent(requireContext(), LanguageSelectedActivity::class.java))
                }
                3 -> {
                    openCameraForIdCardScan()
                }
                4 -> {
                    startQRCodeScan()
                }
            }
        }
        binding.scanItemRV.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        binding.scanItemRV.adapter = adapter
    }

    private fun startQRCodeScan() {
        val barCodeScanner = GmsBarcodeScanning.getClient(requireContext(), barCodeOptions)
        barCodeScanner.startScan()
            .addOnSuccessListener { barcode ->
                lifecycleScope.launch {
                    val formatType = getBarCodeFormat(type = barcode.valueType,barcode)
                    val scanData = getBarcodeResult(type = barcode.valueType,barcode)
                    val scanHistory = ScanHistory(0, formatType, scanData, Utils.getCurrentTimeMills())
                    scannerDB.scannerDao().insertScanHistory(scanHistory)
                }
            }
            .addOnCanceledListener {
                Utils.showToast(requireContext(),getString(R.string.scan_cancelled))
            }
            .addOnFailureListener { e ->
                Utils.showToast(requireContext(),getString(R.string.something_wrong) )
            }
    }

    private fun pdfAdapter() {
        binding.pdfRV.layoutManager = LinearLayoutManager(requireContext())
        binding.pdfRV.setHasFixedSize(true)
        pdfAdapter = PdfAdapter(requireContext()) {
            if (it.fileName.contains(".jpeg", ignoreCase = true) ||
                it.fileName.contains(".jpg", ignoreCase = true) ||
                it.fileName.contains(".png", ignoreCase = true)
            ) {
                BottomSheetForImage { selectedOption ->
                    when (selectedOption) {
                        R.string.share -> shareImage(requireContext(), it.fileUrl)

                        R.string.option_save_gallery -> exportImage(it)

                        R.string.delete -> confirmDelete(it)

                        R.string.option_show -> {
                            PhotoViewDialog.Builder(context = requireContext(), images = listOf(it.fileUrl)) { imageView, url ->
                                Glide.with(this).load(url).into(imageView)
                            }.build().show()
                        }
                    }
                }.show(requireActivity().supportFragmentManager, "BottomSheetForImage")
            } else {
                MyBottomSheetFragment { selectedOption ->
                    when (selectedOption) {
                        R.string.option_rename -> renamePdf(it)

                        R.string.option_edit -> {
                            if (isTextFile(it)) editTextFile(it)
                            else openPdfInEditor(requireContext(), it.fileUrl.toUri())
                        }

                        R.string.option_view -> browsePdfFile(it)

                        R.string.share -> Utils.shareFile(requireContext(), it.fileName, it.fileUrl)

                        R.string.option_print -> {
                            if (isTextFile(it)) Utils.showToast(requireContext(), getString(R.string.print_pdf_only))
                            else printPdf(requireContext(), it.fileUrl.toUri(), it.fileName)
                        }

                        R.string.delete -> confirmDelete(it)
                    }
                }.show(requireActivity().supportFragmentManager, "PdfOptionsBottomSheet")
            }
        }
        binding.pdfRV.adapter = pdfAdapter

        // Observe database changes and update the adapter automatically
        scannerDB.scannerDao().getScanFileList().observe(viewLifecycleOwner) { list ->
            pdfAdapter.updateItems(list)
            
            // Toggle empty state visibility based on data
            if (list.isEmpty()) {
                binding.emptyState.visibility = View.VISIBLE
                binding.tvRecentHeader.visibility = View.GONE
            } else {
                binding.emptyState.visibility = View.GONE
                binding.tvRecentHeader.visibility = View.VISIBLE
            }
        }
    }

    private fun isTextFile(file: ScanFile) = file.fileName.endsWith(".txt", ignoreCase = true)

    private fun editTextFile(file: ScanFile) {
        viewLifecycleOwner.lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    requireContext().contentResolver.openInputStream(file.fileUrl.toUri())
                        ?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            when {
                text == null -> Utils.showToast(requireContext(), getString(R.string.file_unreadable))
                // Too large to hand to another screen safely.
                text.length > MAX_EDITABLE_CHARS -> browsePdfFile(file)
                else -> startActivity(
                    Intent(requireContext(), ScanDetailsActivity::class.java)
                        .putExtra(ScanDetailsActivity.EXTRA_TEXT, text)
                )
            }
        }
    }

    private fun browsePdfFile(file: ScanFile) {
        val intent = Intent(Intent.ACTION_VIEW)
        val uri = if (file.fileUrl.startsWith("content://")) {
            file.fileUrl.toUri()
        } else {
            val fileToOpen = Utils.getSafeFile(file.fileUrl)
            FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.provider",
                fileToOpen
            )
        }
        intent.setDataAndType(uri, mimeTypeFor(file.fileName))
        intent.flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NO_HISTORY

        try {
            requireContext().startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, R.string.no_app_for_file, Toast.LENGTH_SHORT).show()
        }
    }

    private fun exportImage(document: ScanFile) {
        val file = DocumentStore.fileFor(requireContext(), document.fileUrl) ?: Utils.getSafeFile(document.fileUrl)
        saveImageToGallery(requireContext(), file)
    }

    private fun renamePdf(document: ScanFile) {
        showRenameDialog(requireContext(), document.fileName) { name ->
            val renamed = DocumentStore.rename(requireContext(), document, name)
            if (renamed == null) {
                Utils.showToast(requireContext(), getString(R.string.rename_failed))
            } else {
                viewLifecycleOwner.lifecycleScope.launch {
                    scannerDB.scannerDao().updateScanFile(renamed)
                    Utils.showToast(requireContext(), getString(R.string.renamed))
                }
            }
        }
    }
}
