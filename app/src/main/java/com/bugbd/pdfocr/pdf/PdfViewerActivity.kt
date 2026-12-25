package com.bugbd.pdfocr.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.ActivityPdfViewerBinding
import com.bugbd.pdfocr.databinding.PdfThumbItemBinding
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.share.Item
import com.bugbd.pdfocr.share.ShareTools
import com.bugbd.pdfocr.ui.BaseActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.getstream.photoview.PhotoView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Reads a PDF: swipe between pages, pinch to zoom, jump by thumbnail and search its text. */
class PdfViewerActivity : BaseActivity() {
    private lateinit var binding: ActivityPdfViewerBinding
    private val tools = PdfTools(this)
    private val shareTools = ShareTools(this, tools)
    private var pdf: OpenPdf? = null
    private var render: PageRender? = null
    private var hits: List<Hit> = emptyList()
    private var current = 0
    private var searching: Job? = null
    private val name by lazy { intent.getStringExtra(EXTRA_NAME).orEmpty() }
    private val url by lazy { intent.getStringExtra(EXTRA_URL).orEmpty() }

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showSearch(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPdfViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        onBackPressedDispatcher.addCallback(this, back)
        binding.title.text = name
        binding.back.setOnClickListener { finish() }
        binding.search.setOnClickListener { showSearch(!binding.searchBar.isVisible) }
        binding.more.setOnClickListener { showTools() }
        binding.edit.setOnClickListener { tools.run(PdfAction.EDIT, name, url) }
        binding.share.setOnClickListener { shareTools.share(listOf(Item(name, url))) }
        binding.previous.setOnClickListener { move(-1) }
        binding.next.setOnClickListener { move(1) }
        binding.query.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) find()
            action == EditorInfo.IME_ACTION_SEARCH
        }
        binding.thumbs.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        binding.pages.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = showPosition(position)
        })
        open(savedInstanceState?.getInt(KEY_PAGE) ?: 0)
    }

    private fun open(page: Int) {
        lifecycleScope.launch {
            val opened = tools.open(name, url) ?: return@launch finish()
            val renderer = tools.work { PageRender(opened.file) } ?: return@launch finish()
            pdf = opened
            render = renderer
            binding.pages.adapter = Pages(renderer)
            binding.thumbs.adapter = Thumbs(renderer)
            binding.thumbs.itemAnimator = null
            binding.pages.setCurrentItem(page, false)
            showPosition(page)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PAGE, binding.pages.currentItem)
    }

    override fun onDestroy() {
        render?.close()
        super.onDestroy()
    }

    private fun showPosition(position: Int) {
        val count = render?.count ?: return
        binding.position.text = getString(R.string.pdf_position, position + 1, count)
        binding.thumbs.scrollToPosition(position)
        @Suppress("NotifyDataSetChanged")
        binding.thumbs.adapter?.notifyDataSetChanged()
    }

    private fun showTools() {
        val actions = PdfAction.entries.filter { it != PdfAction.MERGE && it != PdfAction.IMAGES }
        val extra = listOf<Pair<Int, () -> Unit>>(
            R.string.option_print to { shareTools.print(Item(name, url)) },
            R.string.save_copy to { shareTools.saveCopy(listOf(Item(name, url))) },
            R.string.pdf_open_other to ::openElsewhere
        )
        val labels = (extra.map { it.first } + actions.map { it.label }).map(::getString)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pdf_tools)
            .setItems(labels.toTypedArray()) { _, which ->
                if (which < extra.size) extra[which].second() else tools.run(actions[which - extra.size], name, url)
            }
            .show()
    }

    private fun openElsewhere() {
        val file = DocumentStore.fileFor(this, url)
        val uri = if (file != null) DocumentStore.uriFor(this, file) else android.net.Uri.parse(url)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            // This app also opens PDFs, so it is left out of the list.
            startActivity(
                Intent.createChooser(view, null).putExtra(
                    Intent.EXTRA_EXCLUDE_COMPONENTS,
                    arrayOf(android.content.ComponentName(this, com.bugbd.pdfocr.importer.ImportActivity::class.java))
                )
            )
        } catch (e: Exception) {
            Utils.showToast(this, getString(R.string.no_app_for_file))
        }
    }

    private fun showSearch(show: Boolean) {
        binding.searchBar.isVisible = show
        back.isEnabled = show
        val keyboard = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (show) {
            binding.query.requestFocus()
            keyboard.showSoftInput(binding.query, 0)
        } else {
            searching?.cancel()
            binding.searching.isVisible = false
            keyboard.hideSoftInputFromWindow(binding.query.windowToken, 0)
            setHits(emptyList())
            binding.matches.text = ""
        }
    }

    private fun find() {
        val file = pdf?.file ?: return
        val query = binding.query.text.toString().trim()
        searching?.cancel()
        setHits(emptyList())
        if (query.isEmpty()) return
        binding.searching.isVisible = true
        searching = lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching { PdfEngine.search(file, query) { !coroutineContext[Job]!!.isActive } }.getOrDefault(emptyList())
            }
            ensureActive()
            binding.searching.isVisible = false
            setHits(found)
            if (found.isEmpty()) binding.matches.setText(R.string.pdf_no_match)
            else show(found.indexOfFirst { it.page >= binding.pages.currentItem }.coerceAtLeast(0))
        }
    }

    @Suppress("NotifyDataSetChanged")
    private fun setHits(found: List<Hit>) {
        hits = found
        current = 0
        binding.matches.text = ""
        binding.previous.isEnabled = found.size > 1
        binding.next.isEnabled = found.size > 1
        binding.pages.adapter?.notifyDataSetChanged()
    }

    private fun move(step: Int) {
        if (hits.isNotEmpty()) show(Math.floorMod(current + step, hits.size))
    }

    @Suppress("NotifyDataSetChanged")
    private fun show(index: Int) {
        current = index
        binding.matches.text = getString(R.string.pdf_match_position, index + 1, hits.size)
        binding.pages.setCurrentItem(hits[index].page, false)
        binding.pages.adapter?.notifyDataSetChanged()
    }

    private inner class Pages(private val renderer: PageRender) : RecyclerView.Adapter<PageHolder>() {
        override fun getItemCount() = renderer.count

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = PageHolder(PhotoView(parent.context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            maximumScale = 5f
            mediumScale = 2.5f
        })

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            holder.job?.cancel()
            holder.view.setImageDrawable(null)
            holder.view.contentDescription = getString(R.string.pdf_position, position + 1, renderer.count)
            val width = (resources.displayMetrics.widthPixels * 1.5f).toInt().coerceAtMost(2000)
            holder.job = lifecycleScope.launch {
                val bitmap = withContext(Dispatchers.IO) { runCatching { renderer.draw(position, width) }.getOrNull() }
                    ?: return@launch
                val paint = Paint().apply { color = Color.argb(90, 255, 200, 0) }
                val chosen = Paint().apply { color = Color.argb(130, 255, 120, 0) }
                val canvas = Canvas(bitmap)
                hits.forEachIndexed { i, hit ->
                    if (hit.page != position) return@forEachIndexed
                    canvas.drawRect(
                        hit.rect.left * bitmap.width, hit.rect.top * bitmap.height,
                        hit.rect.right * bitmap.width, hit.rect.bottom * bitmap.height,
                        if (i == current) chosen else paint
                    )
                }
                holder.view.setImageBitmap(bitmap)
            }
        }
    }

    private class PageHolder(val view: PhotoView) : RecyclerView.ViewHolder(view) {
        var job: Job? = null
    }

    private inner class Thumbs(private val renderer: PageRender) : RecyclerView.Adapter<ThumbHolder>() {
        override fun getItemCount() = renderer.count

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            ThumbHolder(PdfThumbItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: ThumbHolder, position: Int) {
            val views = holder.views
            views.number.text = getString(R.string.number_only, position + 1)
            views.root.isChecked = position == binding.pages.currentItem
            views.root.contentDescription = getString(R.string.pdf_position, position + 1, renderer.count)
            views.root.setOnClickListener { binding.pages.setCurrentItem(position, false) }
            if (holder.page == position) return
            holder.page = position
            holder.job?.cancel()
            views.image.setImageDrawable(null)
            holder.job = lifecycleScope.launch {
                views.image.setImageBitmap(withContext(Dispatchers.IO) { runCatching { renderer.draw(position, 140) }.getOrNull() })
            }
        }
    }

    private class ThumbHolder(val views: PdfThumbItemBinding) : RecyclerView.ViewHolder(views.root) {
        var page = -1
        var job: Job? = null
    }

    companion object {
        private const val EXTRA_NAME = "name"
        private const val EXTRA_URL = "url"
        private const val KEY_PAGE = "page"

        fun intent(context: Context, name: String, url: String): Intent =
            Intent(context, PdfViewerActivity::class.java).putExtra(EXTRA_NAME, name).putExtra(EXTRA_URL, url)
    }
}
