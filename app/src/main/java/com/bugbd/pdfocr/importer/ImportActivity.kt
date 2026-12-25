package com.bugbd.pdfocr.importer

import android.content.res.ColorStateList
import com.bugbd.pdfocr.ui.FileFormat
import com.bugbd.pdfocr.ui.showFormat
import com.bugbd.pdfocr.ui.showFormatIcon
import com.bugbd.pdfocr.ui.showPreview
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.bugbd.pdfocr.MainActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.ActivityImportBinding
import com.bugbd.pdfocr.databinding.ImportItemBinding
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.ui.BaseActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Shows the chosen files before they are added, whether they came from the file picker, a folder or
 * another app.
 */
class ImportActivity : BaseActivity() {
    private lateinit var binding: ActivityImportBinding
    private val viewModel: ImportViewModel by viewModels()
    private val adapter = Rows()
    private var state = ImportState()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityImportBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val uris = incoming(intent)
        if (uris.isEmpty()) {
            Utils.showToast(this, getString(R.string.import_nothing))
            return finish()
        }
        binding.files.layoutManager = LinearLayoutManager(this)
        binding.files.adapter = adapter
        binding.files.itemAnimator = null
        binding.close.setOnClickListener { finish() }
        binding.stop.setOnClickListener { if (state.saving) finish() else viewModel.stopReading() }
        binding.add.setOnClickListener { viewModel.save() }
        viewModel.state.observe(this, ::render)
        viewModel.read(uris)
    }

    private fun incoming(intent: Intent): List<Uri> {
        val found = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(stream(intent))
            else -> streams(intent)
        }
        return found.filter { Imports.accepts(this, it) }.distinct().take(MAX_FILES)
    }

    @Suppress("DEPRECATION")
    private fun stream(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else intent.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streams(intent: Intent): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()

    @android.annotation.SuppressLint("NotifyDataSetChanged")
    private fun render(next: ImportState) {
        state = next
        val progress = next.progress
        binding.progressPanel.isVisible = progress != null
        if (progress != null) {
            binding.progressText.text = getString(
                if (next.saving) R.string.import_saving else R.string.import_reading, progress.first, progress.second
            )
            binding.progress.setProgressCompat(progress.first * 100 / progress.second, true)
        }
        binding.add.isEnabled = progress == null && !next.saving && next.chosen.isNotEmpty()
        binding.add.text = getString(R.string.import_count, next.chosen.size)
        adapter.notifyDataSetChanged()
        next.done?.let { (added, failed) ->
            Utils.showToast(
                this,
                if (failed > 0) getString(R.string.save_failed) else getString(R.string.imported_count, added)
            )
            // Coming from another app, show where the files went.
            if (intent.action != null && added > 0) startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }

    override fun onDestroy() {
        if (isFinishing) viewModel.discard()
        super.onDestroy()
    }

    private fun thumbnail(view: ImageView, candidate: Candidate) {
        val file = candidate.temporary
        view.showPreview()
        if (file == null) {
            view.scaleType = ImageView.ScaleType.CENTER
            view.setImageResource(R.drawable.ic_warning)
            view.imageTintList = ColorStateList.valueOf(getColor(R.color.errorColor))
            return
        }
        if (candidate.kind != FileKind.PDF) {
            view.load(file)
            return
        }
        view.setImageBitmap(firstPage(file, 240) ?: return view.showFormatIcon(FileFormat.PDF))
    }

    private fun firstPage(file: java.io.File, width: Int): Bitmap? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                renderer.openPage(0).use { page ->
                    val height = (width.toLong() * page.height / page.width).toInt().coerceIn(1, width * 3)
                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(android.graphics.Color.WHITE)
                        page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    }.getOrNull()

    private fun preview(candidate: Candidate) {
        val image = ImageView(this).apply {
            adjustViewBounds = true
            val margin = resources.getDimensionPixelSize(R.dimen.spacing_m)
            setPadding(margin, margin, margin, 0)
        }
        val file = candidate.temporary ?: return
        if (candidate.kind == FileKind.PDF) image.setImageBitmap(firstPage(file, 1000)) else image.load(file)
        MaterialAlertDialogBuilder(this)
            .setTitle(candidate.name)
            .setView(image)
            .setPositiveButton(R.string.done, null)
            .show()
    }

    private fun status(candidate: Candidate): String = when (candidate.status) {
        ImportStatus.READY -> listOfNotNull(
            Formatter.formatShortFileSize(this, candidate.size),
            getString(R.string.page_count, candidate.pages).takeIf { candidate.kind == FileKind.PDF }
        ).joinToString(" · ")
        ImportStatus.DUPLICATE -> getString(R.string.import_duplicate)
        ImportStatus.DAMAGED -> getString(R.string.import_damaged)
        ImportStatus.PROTECTED -> getString(R.string.import_protected)
        ImportStatus.UNSUPPORTED -> getString(R.string.import_unsupported)
        ImportStatus.TOO_LARGE -> getString(R.string.import_too_large)
        ImportStatus.UNREADABLE -> getString(R.string.file_unreadable)
    }

    private inner class Rows : RecyclerView.Adapter<Row>() {
        override fun getItemCount() = state.candidates.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Row(ImportItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Row, position: Int) {
            val candidate = state.candidates[position]
            val views = holder.views
            views.name.text = candidate.name
            views.details.text = status(candidate)
            views.check.isChecked = position in state.chosen
            views.check.isEnabled = candidate.usable && !state.saving
            // Redrawing a thumbnail for every change would flicker.
            if (views.image.tag != candidate) {
                views.image.tag = candidate
                thumbnail(views.image, candidate)
            }
            views.root.setOnClickListener { viewModel.toggle(holder.bindingAdapterPosition) }
            views.image.setOnClickListener { preview(candidate) }
        }
    }

    private class Row(val views: ImportItemBinding) : RecyclerView.ViewHolder(views.root)

    companion object {
        const val MAX_FILES = 100

        /** For files chosen inside the app. */
        fun intent(context: Context, uris: List<Uri>): Intent =
            Intent(context, ImportActivity::class.java)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply {
                    clipData = ClipData.newRawUri("", uris.first()).also { clip ->
                        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                    }
                }
    }
}
