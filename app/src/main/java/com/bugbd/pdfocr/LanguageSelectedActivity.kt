package com.bugbd.pdfocr

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.bugbd.pdfocr.ui.BaseActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import com.bugbd.pdfocr.adapter.LanguageAdapter
import com.bugbd.pdfocr.databinding.ActivityLanguageSelectedBinding
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.ocr.OcrLanguage
import com.bugbd.pdfocr.ocr.OcrProgress
import com.bugbd.pdfocr.ocr.OcrResult
import com.bugbd.pdfocr.ocr.OcrState
import com.bugbd.pdfocr.ocr.OcrViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

/** OCR entry screen: choose languages, then scan pages or pick images / PDFs. */
class LanguageSelectedActivity : BaseActivity() {

    private lateinit var binding: ActivityLanguageSelectedBinding
    private val viewModel: OcrViewModel by viewModels()

    private val scannerLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val pages = GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages
                viewModel.start(pages.orEmpty().map { it.imageUri })
            }
        }

    // System pickers grant access to the chosen files only; no storage permission is needed.
    private val imagePicker =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_IMAGES)) { uris: List<Uri> ->
            viewModel.start(uris)
        }

    private val pdfPicker =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            viewModel.start(uris)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityLanguageSelectedBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.mainLayout) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        val remembered = savedInstanceState?.getStringArrayList(KEY_LANGUAGES)
            ?: preferences.getStringSet(KEY_LANGUAGES, null)?.toList()
        remembered?.mapNotNull { name -> OcrLanguage.entries.find { it.name == name } }?.takeIf { it.isNotEmpty() }?.let {
            viewModel.selectedLanguages.clear()
            viewModel.selectedLanguages.addAll(it)
        }
        binding.languageRV.layoutManager = GridLayoutManager(this, 2)
        binding.languageRV.adapter = LanguageAdapter(viewModel.selectedLanguages)

        binding.icBackImg.setOnClickListener { finish() }
        binding.gotoScan.setOnClickListener { openScanner() }
        binding.pickImages.setOnClickListener {
            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.pickPdf.setOnClickListener { pdfPicker.launch(arrayOf("application/pdf")) }
        binding.cancelOcr.setOnClickListener { viewModel.cancel() }

        // Opened from a saved document: read it directly instead of asking for files again.
        intent.getStringExtra(EXTRA_INPUT)?.let { input ->
            binding.sourceTitle.isVisible = false
            binding.sources.isVisible = false
            binding.readDocument.isVisible = true
            binding.readDocument.setOnClickListener { viewModel.start(listOf(Uri.parse(input))) }
        }

        viewModel.state.observe(this, ::render)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_LANGUAGES, ArrayList(viewModel.selectedLanguages.map { it.name }))
    }

    private fun openScanner() {
        val options = GmsDocumentScannerOptions.Builder()
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setGalleryImportAllowed(true)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setPageLimit(MAX_SCAN_PAGES)
            .build()
        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(this)
            .addOnSuccessListener { scannerLauncher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener {
                Utils.showToast(this, getString(R.string.scanner_unavailable))
            }
    }

    private fun render(state: OcrState) {
        val running = state is OcrState.Running
        binding.actions.isVisible = !running
        binding.progressPanel.isVisible = running
        binding.languageRV.alpha = if (running) 0.5f else 1f
        binding.root.keepScreenOn = running

        when (state) {
            is OcrState.Running -> {
                getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                    .putStringSet(KEY_LANGUAGES, viewModel.selectedLanguages.map { it.name }.toSet()).apply()
                showProgress(state.progress)
            }
            is OcrState.Done -> {
                viewModel.consume()
                showResult(state.result)
            }
            is OcrState.Failed -> {
                viewModel.consume()
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.ocr_failed_title)
                    .setMessage(state.message)
                    .setPositiveButton(R.string.ok, null)
                    .show()
            }
            OcrState.Idle -> Unit
        }
    }

    private fun showProgress(progress: OcrProgress?) {
        binding.progressText.text = when {
            progress == null -> getString(R.string.ocr_preparing)
            progress.downloadingModel -> getString(R.string.ocr_downloading_model)
            progress.fileCount > 1 -> getString(
                R.string.ocr_progress_file, progress.file, progress.fileCount, progress.page, progress.pageCount
            )
            else -> getString(R.string.ocr_progress_page, progress.page, progress.pageCount)
        }
    }

    private fun showResult(result: OcrResult) {
        fun open() {
            startActivity(
                Intent(this, ScanDetailsActivity::class.java)
                    .putExtra(ScanDetailsActivity.EXTRA_RESULT_DIR, result.directory.name)
            )
            finish()
        }
        if (result.problems.isEmpty()) {
            open()
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ocr_partial_title)
                .setMessage(result.problems.take(5).joinToString("\n"))
                .setCancelable(false)
                .setPositiveButton(R.string.ok) { _, _ -> open() }
                .show()
        }
    }

    companion object {
        const val EXTRA_INPUT = "input"
        private const val PREFERENCES = "ocr"
        private const val KEY_LANGUAGES = "languages"
        private const val MAX_IMAGES = 50
        private const val MAX_SCAN_PAGES = 50
    }
}
