package com.bugbd.pdfocr

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import com.bugbd.pdfocr.ui.BaseActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import android.text.style.BackgroundColorSpan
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
import com.bugbd.pdfocr.ocr.Receipt
import com.bugbd.pdfocr.ocr.Translator
import com.google.android.material.color.MaterialColors
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.bugbd.pdfocr.databinding.SheetTranslateBinding
import android.view.View
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import java.util.Locale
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

        intent.getStringExtra(EXTRA_TITLE)?.let { binding.tvTitle.text = it }
        showCounts()
        binding.editTextContent.doAfterTextChanged { showCounts() }
        binding.icCopy.setOnClickListener { copyTextToClipboard() }
        binding.saveIcon.setOnClickListener { showExportOptions() }
        binding.icBackImg.setOnClickListener { finish() }
        binding.share.setOnClickListener { shareText() }
        binding.translate.setOnClickListener { chooseTranslation() }
        binding.receipt.setOnClickListener { showReceipt() }
        binding.find.setOnClickListener {
            binding.findBar.isVisible = !binding.findBar.isVisible
            if (binding.findBar.isVisible) binding.findText.requestFocus() else clearMatch()
        }
        binding.findText.doAfterTextChanged { matchAt = -1; find() }
        binding.findText.setOnEditorActionListener { _, _, _ -> find(); true }
        binding.findNext.setOnClickListener { find() }
    }

    private val text get() = binding.editTextContent.text.toString()
    private var matchAt = -1
    private val highlight by lazy {
        BackgroundColorSpan(
            MaterialColors.getColor(binding.root, com.google.android.material.R.attr.colorPrimaryContainer)
        )
    }

    private fun clearMatch() = binding.editTextContent.text.removeSpan(highlight)

    /** Highlights the next place the words appear, going round to the top after the last one. */
    private fun find() {
        clearMatch()
        val wanted = binding.findText.text.toString()
        if (wanted.isEmpty()) {
            binding.findCount.text = ""
            return
        }
        val found = generateSequence(text.indexOf(wanted, 0, true)) {
            text.indexOf(wanted, it + wanted.length, true)
        }.takeWhile { it >= 0 }.toList()
        if (found.isEmpty()) {
            binding.findCount.setText(R.string.not_found)
            return
        }
        val index = found.indexOfFirst { it > matchAt }.coerceAtLeast(0)
        matchAt = found[index]
        binding.findCount.text = getString(R.string.match_count, index + 1, found.size)
        binding.editTextContent.text.setSpan(highlight, matchAt, matchAt + wanted.length, 0)
        binding.editTextContent.layout?.let {
            binding.scroll.smoothScrollTo(0, it.getLineTop(it.getLineForOffset(matchAt)))
        }
    }

    private fun shareText() {
        if (text.isBlank()) return Utils.showToast(this, getString(R.string.no_text_yet))
        try {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(send, getString(R.string.share)))
        } catch (e: RuntimeException) {
            Toast.makeText(this, R.string.copy_too_long, Toast.LENGTH_LONG).show()
        }
    }

    private fun showReceipt() {
        val receipt = Receipt.parse(text)
        val missing = getString(R.string.not_found)
        val summary = listOf(
            R.string.receipt_shop to receipt.shop,
            R.string.receipt_date to receipt.date,
            R.string.receipt_total to receipt.total
        ).joinToString("\n") { (label, value) -> "${getString(label)}: ${value ?: missing}" }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.receipt_details)
            .setMessage(summary + "\n\n" + getString(R.string.receipt_check))
            .setPositiveButton(R.string.copy) { _, _ -> copy(summary) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun languageName(code: String): String {
        val here = ContextCompat.getContextForLanguage(this).resources.configuration.locales[0]
        return Locale(code).getDisplayLanguage(here)
    }

    private var sheet: BottomSheetDialog? = null

    /** Both languages are chosen in one popup, which then shows the progress too. */
    private fun chooseTranslation() {
        if (text.isBlank()) return Utils.showToast(this, getString(R.string.no_text_yet))
        val dialog = BottomSheetDialog(this)
        val views = SheetTranslateBinding.inflate(layoutInflater)
        dialog.setContentView(views.root)
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED

        val preferences = getSharedPreferences("ocr", MODE_PRIVATE)
        val codes = Translator.LANGUAGES
        val names = codes.map(::languageName).toTypedArray()
        var from = Translator.guess(text)
        val here = ContextCompat.getContextForLanguage(this).resources.configuration.locales[0].language
        var to = preferences.getString(KEY_TARGET, null)?.takeIf { it in codes && it != from }
            ?: listOf(here, "en", "bn").first { it in codes && it != from }
        var job: Job? = null

        fun show() {
            views.from.setText(languageName(from), false)
            views.to.setText(languageName(to), false)
            views.start.isEnabled = from != to
            views.status.setText(if (from == to) R.string.choose_two_languages else R.string.translation_note)
        }

        fun setRunning(running: Boolean) {
            views.progress.isVisible = running
            listOf(views.from, views.to, views.swap, views.start).forEach { it.isEnabled = !running }
            (views.from.parent.parent as View).isEnabled = !running
            (views.to.parent.parent as View).isEnabled = !running
        }

        views.from.setSimpleItems(names)
        views.to.setSimpleItems(names)
        views.from.setOnItemClickListener { _, _, position, _ -> from = codes[position]; show() }
        views.to.setOnItemClickListener { _, _, position, _ -> to = codes[position]; show() }
        views.swap.setOnClickListener {
            from = to.also { to = from }
            show()
        }
        views.close.setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener { job?.cancel() }
        views.start.setOnClickListener {
            preferences.edit().putString(KEY_TARGET, to).apply()
            val source = text
            val title = getString(R.string.translated_title, languageName(from), languageName(to))
            setRunning(true)
            views.status.setText(R.string.translation_downloading)
            job = lifecycleScope.launch {
                try {
                    val result = Translator.translate(source, from, to) { views.status.setText(R.string.translating) }
                    val folder = File(File(cacheDir, OcrProcessor.SESSION_ROOT), "translation-${System.currentTimeMillis()}")
                    withContext(Dispatchers.IO) {
                        folder.mkdirs()
                        File(folder, OcrProcessor.TEXT_FILE).writeText(result)
                    }
                    startActivity(
                        Intent(this@ScanDetailsActivity, ScanDetailsActivity::class.java)
                            .putExtra(EXTRA_RESULT_DIR, folder.name)
                            .putExtra(EXTRA_TITLE, title)
                    )
                    dialog.dismiss()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    setRunning(false)
                    views.status.setText(R.string.translation_failed)
                }
            }
        }
        show()
        sheet = dialog
        dialog.show()
    }

    override fun onDestroy() {
        sheet?.dismiss()
        super.onDestroy()
    }

    private fun showCounts() {
        val words = text.split(Regex("\\s+")).count { it.isNotEmpty() }
        binding.meta.text = getString(R.string.text_counts, words, text.length)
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
        val words = text.take(20_000)
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val uri = exportDocument(applicationContext, fileName, mimeTypeFor(fileName), write)
                    ScannerDB.getInstance(applicationContext).scannerDao().insertScanFile(
                        ScanFile(
                            fileName = fileName, fileUrl = uri.toString(), time = Utils.getCurrentTimeMills(),
                            textContent = words
                        )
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

    private fun copyTextToClipboard() = copy(text)

    private fun copy(content: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        try {
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.scan_details), content))
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
        } catch (e: RuntimeException) {
            Toast.makeText(this, R.string.copy_too_long, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val EXTRA_TEXT = "scanned_text"
        const val EXTRA_RESULT_DIR = "ocr_result"
        const val EXTRA_TITLE = "title"
        private const val KEY_TARGET = "translate_to"
        private const val EDITED_FILE = "edited.txt"
    }
}
