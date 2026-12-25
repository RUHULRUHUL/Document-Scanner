package com.bugbd.pdfocr.pdf

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.ActivityPageOrganizerBinding
import com.bugbd.pdfocr.databinding.PdfPageItemBinding
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.ui.BaseActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** A page in the list being arranged. [key] keeps copies of the same page apart. */
data class OrganizedPage(val key: Long, val ref: PageRef)

/** Keeps the arrangement while the screen turns. */
class OrganizerViewModel(application: Application) : AndroidViewModel(application) {
    val pages = mutableListOf<OrganizedPage>()
    val selected = mutableSetOf<Long>()
    var changed = false
    private var nextKey = 0L
    private val renderers = mutableMapOf<File, PageRender>()
    private val cache = LruCache<String, Bitmap>(60)
    val loading = Mutex()

    fun add(file: File, count: Int, at: Int = pages.size) {
        pages.addAll(at, (0 until count).map { OrganizedPage(nextKey++, PageRef(file, it)) })
    }

    fun copy(page: OrganizedPage) = OrganizedPage(nextKey++, page.ref)

    @Synchronized
    fun thumbnail(ref: PageRef): Bitmap? {
        val key = "${ref.file.path}:${ref.index}"
        return cache.get(key) ?: renderers.getOrPut(ref.file) { PageRender(ref.file) }
            .draw(ref.index, 280)?.also { cache.put(key, it) }
    }

    override fun onCleared() = renderers.values.forEach { it.close() }
}

/** Merge, split, extract, delete, reorder, rotate, duplicate, insert and crop, then save a new copy. */
class PageOrganizerActivity : BaseActivity() {
    private lateinit var binding: ActivityPageOrganizerBinding
    private val model: OrganizerViewModel by viewModels()
    private val tools = PdfTools(this)
    private val adapter = Pages()
    private val name by lazy { intent.getStringExtra(EXTRA_NAME).orEmpty() }

    private val insertPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) insert(uri)
    }

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (model.selected.isNotEmpty()) {
                model.selected.clear()
                render()
            } else close()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPageOrganizerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        PdfEngine.init(this)
        onBackPressedDispatcher.addCallback(this, back)
        binding.pages.layoutManager = GridLayoutManager(this, if (resources.configuration.screenWidthDp >= 600) 5 else 3)
        binding.pages.adapter = adapter
        ItemTouchHelper(drag).attachToRecyclerView(binding.pages)

        binding.close.setOnClickListener { close() }
        binding.save.setOnClickListener { save() }
        binding.selectAll.setOnClickListener {
            if (model.selected.size == model.pages.size) model.selected.clear()
            else model.selected.addAll(model.pages.map { it.key })
            render()
        }
        binding.rotate.setOnClickListener { change { it.copy(rotate = (it.rotate + 90) % 360) } }
        binding.duplicate.setOnClickListener { duplicate() }
        binding.delete.setOnClickListener { delete() }
        binding.crop.setOnClickListener { crop() }
        binding.extract.setOnClickListener { extract() }
        binding.insert.setOnClickListener { insertPdf.launch(arrayOf("application/pdf", "image/*")) }
        binding.split.setOnClickListener { split() }

        if (model.pages.isEmpty()) load() else render()
    }

    private fun load() {
        val files = intent.getStringArrayListExtra(EXTRA_FILES).orEmpty().map(::File)
        lifecycleScope.launch {
            val counts = tools.work { files.map { PdfEngine.pageCount(it) } } ?: return@launch finish()
            files.zip(counts).forEach { (file, count) -> model.add(file, count) }
            // Joining files is already a change worth saving.
            model.changed = intent.getBooleanExtra(EXTRA_MERGED, false)
            render()
        }
    }

    @Suppress("NotifyDataSetChanged")
    private fun render() {
        adapter.notifyDataSetChanged()
        val count = model.selected.size
        binding.title.text = if (count > 0) getString(R.string.selected_count, count)
        else getString(R.string.pdf_page_total, model.pages.size)
        listOf(binding.rotate, binding.duplicate, binding.delete, binding.crop, binding.extract)
            .forEach { it.isEnabled = count > 0 }
        binding.save.isEnabled = model.pages.isNotEmpty()
    }

    /** The selected pages, in the order they are shown. */
    private fun chosen() = model.pages.filter { it.key in model.selected }

    private fun change(edit: (PageRef) -> PageRef) {
        model.pages.replaceAll { if (it.key in model.selected) it.copy(ref = edit(it.ref)) else it }
        model.changed = true
        render()
    }

    private fun duplicate() {
        var i = 0
        while (i < model.pages.size) {
            val page = model.pages[i]
            if (page.key in model.selected) model.pages.add(++i, model.copy(page))
            i++
        }
        model.changed = true
        render()
    }

    private fun delete() {
        if (model.selected.size == model.pages.size) return Utils.showToast(this, getString(R.string.pdf_keep_one))
        model.pages.removeAll { it.key in model.selected }
        model.selected.clear()
        model.changed = true
        render()
    }

    private fun crop() {
        val values = FloatArray(4)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val space = resources.getDimensionPixelSize(R.dimen.spacing_l)
            setPadding(space, space / 2, space, 0)
        }
        listOf(R.string.pdf_left, R.string.pdf_top, R.string.pdf_right, R.string.pdf_bottom).forEachIndexed { i, label ->
            val text = TextView(this).apply { this.text = getString(R.string.pdf_crop_value, getString(label), 0) }
            val slider = Slider(this).apply {
                valueFrom = 0f
                valueTo = 40f
                stepSize = 1f
                contentDescription = getString(label)
                addOnChangeListener { _, value, _ ->
                    values[i] = value / 100
                    text.text = getString(R.string.pdf_crop_value, getString(label), value.toInt())
                }
            }
            column.addView(text)
            column.addView(slider)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pdf_crop_title)
            .setView(column)
            .setPositiveButton(R.string.done) { _, _ ->
                change { it.copy(crop = Crop(values[0], values[1], values[2], values[3])) }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun insert(uri: Uri) {
        // New pages go after the last selected page, or at the end.
        val after = model.pages.indexOfLast { it.key in model.selected }
        lifecycleScope.launch {
            val added = if (contentResolver.getType(uri) == "application/pdf") {
                tools.open(getString(R.string.pdf_insert), uri.toString())?.file ?: return@launch
            } else {
                tools.work {
                    PdfFiles.temp(applicationContext).also {
                        PdfEngine.imagesToPdf(applicationContext, listOf(uri), PaperSize.A4, Orientation.AUTO, 24f, it)
                    }
                } ?: return@launch
            }
            val count = tools.work { PdfEngine.pageCount(added) } ?: return@launch
            model.add(added, count, if (after >= 0) after + 1 else model.pages.size)
            model.changed = true
            render()
        }
    }

    private fun save() {
        val suffix = if (intent.getBooleanExtra(EXTRA_MERGED, false)) "merged" else "edited"
        val refs = model.pages.map { it.ref }
        lifecycleScope.launch {
            val saved = tools.work {
                val out = PdfFiles.temp(applicationContext)
                PdfEngine.build(refs, out)
                PdfFiles.save(applicationContext, out, PdfFiles.newName(name, suffix))
            } ?: return@launch
            tools.saved(saved)
            finish()
        }
    }

    private fun extract() {
        val refs = chosen().map { it.ref }
        lifecycleScope.launch {
            tools.saved(tools.work {
                val out = PdfFiles.temp(applicationContext)
                PdfEngine.build(refs, out)
                PdfFiles.save(applicationContext, out, PdfFiles.newName(name, "pages"))
            })
        }
    }

    private fun split() {
        val total = model.pages.size
        if (total < 2) return Utils.showToast(this, getString(R.string.pdf_split_short))
        val sizes = listOf(1, 2, 3, 5, 10).filter { it < total }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pdf_split)
            .setItems(sizes.map { getString(R.string.pdf_split_every, it) }.toTypedArray()) { _, which ->
                val groups = PdfMath.groups(total, sizes[which])
                val refs = model.pages.map { it.ref }
                lifecycleScope.launch {
                    val made = tools.work {
                        groups.forEachIndexed { i, range ->
                            val out = PdfFiles.temp(applicationContext)
                            PdfEngine.build(refs.slice(range), out)
                            PdfFiles.save(applicationContext, out, PdfFiles.newName(name, "part${i + 1}"))
                        }
                        groups.size
                    } ?: return@launch
                    Utils.showToast(this@PageOrganizerActivity, getString(R.string.pdf_split_done, made))
                    finish()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun close() {
        if (!model.changed) return finish()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pdf_discard)
            .setPositiveButton(R.string.pdf_discard_yes) { _, _ -> finish() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private val drag = object : ItemTouchHelper.SimpleCallback(
        ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.START or ItemTouchHelper.END, 0
    ) {
        override fun onMove(recycler: RecyclerView, holder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = holder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            model.pages.add(to, model.pages.removeAt(from))
            model.changed = true
            adapter.notifyItemMoved(from, to)
            return true
        }

        override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun clearView(recycler: RecyclerView, holder: RecyclerView.ViewHolder) {
            super.clearView(recycler, holder)
            render()
        }
    }

    private inner class Pages : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = model.pages.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(PdfPageItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val page = model.pages[position]
            val views = holder.views
            views.number.text = getString(R.string.number_only, position + 1)
            views.root.isChecked = page.key in model.selected
            views.root.contentDescription = getString(R.string.pdf_position, position + 1, model.pages.size)
            views.root.setOnClickListener {
                if (!model.selected.remove(page.key)) model.selected.add(page.key)
                render()
            }
            holder.job?.cancel()
            val wanted = "${page.ref}"
            if (views.image.tag == wanted) return
            views.image.setImageDrawable(null)
            holder.job = lifecycleScope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    model.loading.withLock { runCatching { model.thumbnail(page.ref)?.let { shown(it, page.ref) } }.getOrNull() }
                }
                views.image.setImageBitmap(bitmap)
                views.image.tag = wanted
            }
        }
    }

    /** The thumbnail with the rotation and crop it will have. */
    private fun shown(source: Bitmap, ref: PageRef): Bitmap {
        val turned = if (ref.rotate == 0) source else Bitmap.createBitmap(
            source, 0, 0, source.width, source.height, Matrix().apply { postRotate(ref.rotate.toFloat()) }, true
        )
        val crop = ref.crop
        if (crop.isEmpty) return turned
        val x = (turned.width * crop.left).toInt()
        val y = (turned.height * crop.top).toInt()
        return Bitmap.createBitmap(
            turned, x, y,
            (turned.width * (1 - crop.left - crop.right)).toInt().coerceIn(1, turned.width - x),
            (turned.height * (1 - crop.top - crop.bottom)).toInt().coerceIn(1, turned.height - y)
        )
    }

    private class Holder(val views: PdfPageItemBinding) : RecyclerView.ViewHolder(views.root) {
        var job: Job? = null
    }

    companion object {
        private const val EXTRA_FILES = "files"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_MERGED = "merged"

        fun intent(context: Context, files: List<File>, name: String, merged: Boolean = false): Intent =
            Intent(context, PageOrganizerActivity::class.java)
                .putStringArrayListExtra(EXTRA_FILES, ArrayList(files.map { it.path }))
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_MERGED, merged)
    }
}
