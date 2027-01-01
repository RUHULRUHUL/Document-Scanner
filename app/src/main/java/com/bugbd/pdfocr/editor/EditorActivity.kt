package com.bugbd.pdfocr.editor

import com.bugbd.pdfocr.settings.AppSettings
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.util.LruCache
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.ActivityEditorBinding
import com.bugbd.pdfocr.databinding.EditorPageItemBinding
import com.bugbd.pdfocr.databinding.SheetFilterBinding
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.smart.SmartScan
import com.bugbd.pdfocr.ui.BaseActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections

/** All pages of a scan: reorder by holding and dragging, edit one, or select several and change them together. */
class EditorActivity : BaseActivity() {
    private lateinit var binding: ActivityEditorBinding
    private val viewModel: EditorViewModel by viewModels()
    private var project: Project? = null
    private var selecting = false
    private val selected = mutableSetOf<String>()
    private val adapter = PageAdapter()
    private var openedWith = ""

    private val scanner = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val pages = GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages.orEmpty()
        val current = project ?: return@registerForActivityResult
        lifecycleScope.launch {
            binding.busy.isVisible = true
            val added = withContext(Dispatchers.IO) {
                val filter = AppSettings(applicationContext).scanFilter
                pages.mapNotNull { runCatching { current.copyScan(applicationContext, it.imageUri) }.getOrNull() }
                    .map { if (filter == null) it else it.copy(filter = filter) }
            }
            current.pages.addAll(added)
            current.persist()
            binding.busy.isVisible = false
            if (added.size < pages.size) toast(R.string.save_failed)
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        binding.pages.layoutManager = GridLayoutManager(this, 3)
        binding.pages.adapter = adapter
        ItemTouchHelper(dragToReorder).attachToRecyclerView(binding.pages)

        binding.back.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.save.setOnClickListener {
            val current = project ?: return@setOnClickListener
            if (SmartScan.pendingCard(current) == null) viewModel.save(current) else joinCard(current)
        }
        binding.select.setOnClickListener { setSelecting(!selecting) }
        binding.add.setOnClickListener {
            launchPageScanner(scanner, MAX_PAGES_PER_SCAN)
        }
        binding.selectAll.setOnClickListener {
            val all = project?.pages.orEmpty().map { it.file }
            if (selected.size == all.size) selected.clear() else selected.addAll(all)
            refresh()
        }
        binding.rotate.setOnClickListener { changeSelected { it.rotated() } }
        binding.filter.setOnClickListener { chooseFilter() }
        binding.crop.setOnClickListener { cropSelected() }
        binding.delete.setOnClickListener { deleteSelected() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })

        viewModel.state.observe(this) { state ->
            binding.saving.isVisible = state is SaveState.Saving
            binding.root.keepScreenOn = state is SaveState.Saving
            if (state is SaveState.Saving) {
                binding.savingText.text = getString(R.string.saving_page, state.page, state.pageCount)
            }
            if (state == SaveState.Saved) {
                toast(R.string.document_saved)
                setResult(RESULT_OK)
                finish()
            }
            if (state == SaveState.Failed) {
                viewModel.state.value = SaveState.Idle
                toast(R.string.save_failed)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (viewModel.state.value == SaveState.Saved) return
        // Read again: the single-page screen may have changed it.
        project = Project.byName(this, intent.getStringExtra(EXTRA_PROJECT).orEmpty())
        val current = project
        if (current == null) {
            // A save in progress moves the pages; the observer closes the screen when it ends.
            if (viewModel.state.value !is SaveState.Saving) finish()
            return
        }
        if (openedWith.isEmpty()) openedWith = current.pages.joinToString { it.encode() }
        selected.retainAll(current.pages.map { it.file }.toSet())
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_OPENED_WITH, openedWith)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        openedWith = savedInstanceState.getString(KEY_OPENED_WITH).orEmpty()
    }

    @android.annotation.SuppressLint("NotifyDataSetChanged")
    private fun refresh() {
        val count = project?.pages?.size ?: 0
        binding.title.text =
            if (selecting) getString(R.string.selected_count, selected.size)
            else getString(R.string.page_count, count)
        binding.select.setText(if (selecting) R.string.done else R.string.select)
        binding.add.isVisible = !selecting
        binding.hint.isVisible = !selecting && count > 1
        binding.selection.isVisible = selecting
        // The two sides of a card are edited one by one; Done then makes the page.
        val card = project?.let(SmartScan::pendingCard) != null
        binding.save.setText(if (card) R.string.done else R.string.save)
        binding.save.isVisible = !(card && selecting)
        if (card) {
            if (!selecting) binding.title.setText(R.string.mode_id_card)
            binding.add.isVisible = false
            binding.hint.isVisible = !selecting
        }
        binding.hint.setText(if (card) R.string.hint_card_sides else R.string.reorder_hint)
        listOf(binding.rotate, binding.filter, binding.crop, binding.delete).forEach { it.isEnabled = selected.isNotEmpty() }
        adapter.notifyDataSetChanged()
    }

    private fun setSelecting(on: Boolean) {
        selecting = on
        selected.clear()
        refresh()
    }

    private fun changeSelected(change: (PageEdit) -> PageEdit) {
        val current = project ?: return
        current.pages.indices.filter { current.pages[it].file in selected }
            .forEach { current.pages[it] = change(current.pages[it]) }
        current.persist()
        refresh()
    }

    private fun chooseFilter() {
        val current = project ?: return
        val first = current.pages.firstOrNull { it.file in selected } ?: return
        val sheet = BottomSheetDialog(this)
        val views = SheetFilterBinding.inflate(layoutInflater)
        val original = current.original(first)
        // A tap only marks the filter; the pages change when Done is pressed.
        var picked: Filter? = null
        lateinit var strip: FilterStrip
        strip = FilterStrip(views.filters, lifecycleScope) { filter ->
            picked = filter
            strip.show(original, first, filter)
        }
        strip.show(original, first, first.filter)
        views.done.setOnClickListener {
            sheet.dismiss()
            picked?.let { filter ->
                changeSelected { it.copy(filter = filter, strength = 100) }
                toast(R.string.changes_saved)
            }
        }
        sheet.setContentView(views.root)
        sheet.show()
    }

    private fun cropSelected() {
        val current = project ?: return
        val targets = current.pages.indices.filter { current.pages[it].file in selected }
        if (targets.isEmpty()) return
        startActivity(PageActivity.intent(this, current, targets.first(), targets.toIntArray()))
    }

    private fun deleteSelected() {
        val current = project ?: return
        if (selected.size >= current.pages.size) return toast(R.string.keep_one_page)
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.delete_pages_title, selected.size))
            .setPositiveButton(R.string.delete) { _, _ ->
                current.pages.removeAll { it.file in selected }
                current.persist()
                setSelecting(false)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun leave() {
        val current = project
        if (viewModel.state.value is SaveState.Saving) return
        if (selecting) return setSelecting(false)
        if (current == null) return finish()
        val changed = current.pages.joinToString { it.encode() } != openedWith
        if (current.isDraft) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.save_scan_title)
                .setPositiveButton(R.string.save) { _, _ ->
                    if (SmartScan.pendingCard(current) == null) viewModel.save(current)
                    else joinCard(current) { viewModel.save(current) }
                }
                .setNegativeButton(R.string.discard) { _, _ ->
                    current.delete()
                    finish()
                }
                .setNeutralButton(R.string.keep_editing, null)
                .show()
        } else if (changed) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.save_changes_title)
                .setMessage(R.string.save_changes_message)
                .setPositiveButton(R.string.save) { _, _ -> viewModel.save(current) }
                .setNegativeButton(R.string.leave) { _, _ -> finish() }
                .show()
        } else {
            finish()
        }
    }

    /** Makes the A4 page from the edited sides, then does [after]. */
    private fun joinCard(current: Project, after: () -> Unit = {}) {
        binding.save.isEnabled = false
        binding.busy.isVisible = true
        lifecycleScope.launch {
            val joined = withContext(Dispatchers.IO) {
                try {
                    SmartScan.joinCard(current)
                    true
                } catch (e: Exception) {
                    false
                } catch (e: OutOfMemoryError) {
                    false
                }
            }
            binding.save.isEnabled = true
            binding.busy.isVisible = false
            if (!joined) return@launch toast(R.string.save_failed)
            setSelecting(false)
            toast(R.string.card_ready)
            after()
        }
    }

    private fun toast(message: Int) = Utils.showToast(this, getString(message))

    private val dragToReorder = object : ItemTouchHelper.SimpleCallback(
        ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.START or ItemTouchHelper.END, 0
    ) {
        override fun onMove(view: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
            val pages = project?.pages ?: return false
            val a = from.bindingAdapterPosition
            val b = to.bindingAdapterPosition
            if (a < 0 || b < 0) return false
            // Move one step at a time so that the pages in between keep their order.
            if (a < b) for (i in a until b) Collections.swap(pages, i, i + 1)
            else for (i in a downTo b + 1) Collections.swap(pages, i, i - 1)
            adapter.notifyItemMoved(a, b)
            return true
        }

        override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun clearView(view: RecyclerView, holder: RecyclerView.ViewHolder) {
            super.clearView(view, holder)
            project?.persist()
            view.post { refresh() }
        }
    }

    private inner class PageAdapter : RecyclerView.Adapter<PageHolder>() {
        private val thumbnails = object : LruCache<String, Bitmap>(16 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
        }

        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        private val workers = Dispatchers.Default.limitedParallelism(2)

        override fun getItemCount() = project?.pages?.size ?: 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            PageHolder(EditorPageItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            val current = project ?: return
            val page = current.pages[position]
            val views = holder.views
            views.number.text =
                if (SmartScan.pendingCard(current) == null) getString(R.string.number, position + 1)
                else getString(if (position == 0) R.string.side_front else R.string.side_back)
            views.root.contentDescription = getString(R.string.page_number, position + 1)
            views.check.isVisible = selecting
            views.check.isChecked = page.file in selected
            views.root.setOnClickListener {
                val at = holder.bindingAdapterPosition
                if (at < 0) return@setOnClickListener
                if (selecting) {
                    if (!selected.add(page.file)) selected.remove(page.file)
                    refresh()
                } else {
                    startActivity(PageActivity.intent(this@EditorActivity, current, at))
                }
            }

            holder.job?.cancel()
            val key = page.encode()
            val cached = thumbnails.get(key)
            views.image.setImageBitmap(cached)
            if (cached == null) holder.job = lifecycleScope.launch {
                val bitmap = withContext(workers) {
                    runCatching { renderPage(current.original(page), page, THUMB_SIDE) }.getOrNull()
                }
                if (bitmap != null) {
                    thumbnails.put(key, bitmap)
                    views.image.setImageBitmap(bitmap)
                }
            }
        }
    }

    private class PageHolder(val views: EditorPageItemBinding) : RecyclerView.ViewHolder(views.root) {
        var job: Job? = null
    }

    companion object {
        const val EXTRA_PROJECT = "project"
        private const val KEY_OPENED_WITH = "openedWith"

        fun intent(context: Context, project: Project): Intent =
            Intent(context, EditorActivity::class.java).putExtra(EXTRA_PROJECT, project.folder.name)
    }
}
