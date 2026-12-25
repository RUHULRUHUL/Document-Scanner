package com.bugbd.pdfocr

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import com.bugbd.pdfocr.ui.BaseActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.bottom_sheet.FileSaveOptionSelectBottom
import com.bugbd.pdfocr.databinding.ActivityScanDetailsBinding
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.helper.Utils.Companion.dismissDialog
import com.bugbd.pdfocr.helper.Utils.Companion.showDialog
import com.bugbd.pdfocr.helper.exportDocument
import com.bugbd.pdfocr.helper.intiProgressDialog
import com.bugbd.pdfocr.helper.mimeTypeFor
import com.bugbd.pdfocr.helper.writeTextPdf
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.ocr.OcrProcessor
import com.bugbd.pdfocr.ocr.ocrErrorRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

class ScanDetailsActivity : BaseActivity() {

    private lateinit var binding: ActivityScanDetailsBinding
    private lateinit var progressDialog: Dialog

    /** Folder of the OCR run being shown; null when only plain text was passed in. */
    private var resultDir: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityScanDetailsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        progressDialog = intiProgressDialog(context = this, layoutInflater = layoutInflater)

        resultDir = intent.getStringExtra(EXTRA_RESULT_DIR)
            ?.let { File(File(cacheDir, OcrProcessor.SESSION_ROOT), it) }
        val dir = resultDir
        if (dir != null) {
            // A long document is too large for saved state, so edits are kept in the result folder.
            binding.editTextContent.isSaveEnabled = false
            val source = File(dir, EDITED_FILE).takeIf { it.exists() } ?: File(dir, OcrProcessor.TEXT_FILE)
            binding.editTextContent.setText(if (source.exists()) source.readText() else "")
        } else if (savedInstanceState == null) {
            binding.editTextContent.setText(intent.getStringExtra(EXTRA_TEXT).orEmpty())
        }

        binding.icCopy.setOnClickListener { copyTextToClipboard() }
        binding.saveIcon.setOnClickListener { showExportOptions() }
        binding.icBackImg.setOnClickListener { finish() }
    }

    override fun onStop() {
        super.onStop()
        resultDir?.takeIf { it.isDirectory }?.let {
            runCatching { File(it, EDITED_FILE).writeText(binding.editTextContent.text.toString()) }
        }
    }

    private fun showExportOptions() {
        val searchable = resultDir?.let { File(it, OcrProcessor.PDF_FILE) }?.takeIf { it.exists() }
        FileSaveOptionSelectBottom(searchable != null) { option ->
            val stamp = System.currentTimeMillis()
            val text = binding.editTextContent.text.toString()
            when (option) {
                FileSaveOptionSelectBottom.SEARCHABLE_PDF ->
                    save("Searchable-$stamp.pdf") { out -> searchable!!.inputStream().use { it.copyTo(out) } }
                FileSaveOptionSelectBottom.TEXT_PDF ->
                    save("Text-$stamp.pdf") { out -> writeTextPdf(text, out) }
                FileSaveOptionSelectBottom.TXT ->
                    save("Text-$stamp.txt") { out -> out.write(text.toByteArray(Charsets.UTF_8)) }
            }
        }.show(supportFragmentManager, "export")
    }

    private fun save(fileName: String, write: (OutputStream) -> Unit) {
        progressDialog.showDialog()
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val uri = exportDocument(applicationContext, fileName, mimeTypeFor(fileName), write)
                    ScannerDB.getInstance(applicationContext).scannerDao().insertScanFile(
                        ScanFile(fileName = fileName, fileUrl = uri.toString(), time = Utils.getCurrentTimeMills())
                    )
                }
                Utils.showToast(this@ScanDetailsActivity, getString(R.string.saved_file, fileName))
            } catch (e: Exception) {
                val reason = if (e.message?.contains("ENOSPC") == true) ocrErrorRes(e) else R.string.try_again
                Toast.makeText(
                    this@ScanDetailsActivity, getString(R.string.save_failed) + " " + getString(reason), Toast.LENGTH_LONG
                ).show()
            } finally {
                progressDialog.dismissDialog()
            }
        }
    }

    private fun copyTextToClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        try {
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.scan_details), binding.editTextContent.text.toString()))
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
        } catch (e: RuntimeException) {
            Toast.makeText(this, R.string.copy_too_long, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val EXTRA_TEXT = "scanned_text"
        const val EXTRA_RESULT_DIR = "ocr_result"
        private const val EDITED_FILE = "edited.txt"
    }
}
