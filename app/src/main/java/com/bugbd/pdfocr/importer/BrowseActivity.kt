package com.bugbd.pdfocr.importer

import android.content.res.ColorStateList
import android.widget.ImageView
import com.bugbd.pdfocr.ui.FileFormat
import com.bugbd.pdfocr.ui.showFormat
import com.bugbd.pdfocr.ui.showFormatIcon
import com.bugbd.pdfocr.ui.showPreview
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.ActivityBrowseBinding
import com.bugbd.pdfocr.databinding.ImportItemBinding
import com.bugbd.pdfocr.ui.BaseActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One file or folder inside an allowed folder. */
data class Entry(
    val uri: Uri,
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    val modified: Long,
    val thumbnail: Boolean
) {
    val isFolder get() = mime == Document.MIME_TYPE_DIR
}

enum class EntrySort { NAME, NEWEST, SIZE }

/** Folders first, then files in the chosen order, narrowed by the search words. */
fun arrange(entries: List<Entry>, query: String, sort: EntrySort): List<Entry> {
    val found = entries.filter { it.name.contains(query.trim(), ignoreCase = true) }
    val byName = found.sortedBy { it.name.lowercase() }
    val ordered = when (sort) {
        EntrySort.NAME -> byName
        EntrySort.NEWEST -> byName.sortedByDescending { it.modified }
        EntrySort.SIZE -> byName.sortedByDescending { it.size }
    }
    return ordered.sortedByDescending { it.isFolder }
}

/**
 * Browses only the folders the user has allowed through Android's own chooser, so the app needs no
 * storage permission.
 */
class BrowseActivity : BaseActivity() {
    private lateinit var binding: ActivityBrowseBinding
    private var tree: Uri? = null
    private val path = mutableListOf<Pair<String, String>>() // document id to name
    private var entries: List<Entry> = emptyList()
    private var shown: List<Entry> = emptyList()
    private val selected = linkedSetOf<Uri>()
    private var sort = EntrySort.NAME
    private var loading: Job? = null
    private val adapter = Rows()

    private val addFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            enter(uri)
        }
    }

    private val importing = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        selected.clear()
        render()
    }

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = goUp()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityBrowseBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        onBackPressedDispatcher.addCallback(this, back)
        binding.files.layoutManager = LinearLayoutManager(this)
        binding.files.adapter = adapter
        binding.files.itemAnimator = null
        binding.back.setOnClickListener { goUp() }
        binding.addFolder.setOnClickListener { addFolder.launch(null) }
        binding.sort.setOnClickListener { chooseSort() }
        binding.search.doAfterTextChanged { render() }
        binding.add.setOnClickListener { importing.launch(ImportActivity.intent(this, selected.toList())) }

        savedInstanceState?.let { saved ->
            val ids = saved.getStringArrayList(KEY_IDS).orEmpty()
            val names = saved.getStringArrayList(KEY_NAMES).orEmpty()
            path.addAll(ids.zip(names))
            tree = saved.getString(KEY_TREE)?.let(Uri::parse)
            sort = EntrySort.entries[saved.getInt(KEY_SORT)]
        }
        load()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_IDS, ArrayList(path.map { it.first }))
        outState.putStringArrayList(KEY_NAMES, ArrayList(path.map { it.second }))
        outState.putString(KEY_TREE, tree?.toString())
        outState.putInt(KEY_SORT, sort.ordinal)
    }

    private fun allowed() = contentResolver.persistedUriPermissions
        .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
        .map { it.uri }

    private fun enter(root: Uri) {
        tree = root
        path.clear()
        val id = DocumentsContract.getTreeDocumentId(root)
        path.add(id to rootName(root))
        load()
    }

    private fun rootName(root: Uri): String {
        val id = DocumentsContract.getTreeDocumentId(root)
        return id.substringAfterLast('/').substringAfterLast(':').ifEmpty { getString(R.string.storage) }
    }

    private fun goUp() {
        when {
            path.size > 1 -> {
                path.removeAt(path.lastIndex)
                load()
            }

            path.isNotEmpty() -> {
                tree = null
                path.clear()
                load()
            }

            else -> finish()
        }
    }

    private fun load() {
        loading?.cancel()
        binding.search.text?.clear()
        entries = emptyList()
        val root = tree
        if (root == null) {
            render()
            return
        }
        binding.loading.isVisible = true
        val folder = path.last().first
        loading = lifecycleScope.launch {
            entries = withContext(Dispatchers.IO) { runCatching { children(root, folder) }.getOrDefault(emptyList()) }
            binding.loading.isVisible = false
            render()
        }
        render()
    }

    private fun children(root: Uri, folder: String): List<Entry> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(root, folder)
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS
        )
        val result = mutableListOf<Entry>()
        contentResolver.query(uri, columns, null, null, null)?.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                val mime = it.getString(2).orEmpty()
                val name = it.getString(1).orEmpty()
                // Hidden folders and file types that cannot be imported are left out.
                if (name.startsWith(".") || (mime != Document.MIME_TYPE_DIR && mime !in FileKind.MIME_TYPES)) continue
                result += Entry(
                    DocumentsContract.buildDocumentUriUsingTree(root, id), id, name, mime,
                    it.getLong(3), it.getLong(4), it.getInt(5) and Document.FLAG_SUPPORTS_THUMBNAIL != 0
                )
            }
        }
        return result
    }

    @android.annotation.SuppressLint("NotifyDataSetChanged")
    private fun render() {
        val atStart = tree == null
        shown = if (atStart) allowed().map {
            Entry(it, "", rootName(it), Document.MIME_TYPE_DIR, 0, 0, false)
        } else arrange(entries, binding.search.text.toString(), sort)
        adapter.notifyDataSetChanged()

        binding.title.text = if (atStart) getString(R.string.browse_title) else path.last().second
        binding.searchBox.isVisible = !atStart
        binding.sort.isVisible = !atStart
        binding.crumbScroll.isVisible = !atStart
        showCrumbs()
        binding.note.isVisible = atStart
        binding.addFolder.isVisible = atStart
        binding.add.isVisible = selected.isNotEmpty()
        binding.add.text = getString(R.string.import_count, selected.size)
        binding.empty.isVisible = !binding.loading.isVisible && shown.isEmpty()
        binding.empty.setText(if (atStart) R.string.no_folders else R.string.nothing_here)
        if (atStart) binding.loading.isVisible = false
    }

    private fun showCrumbs() {
        binding.crumbs.removeAllViews()
        path.forEachIndexed { index, (_, name) ->
            val crumb = MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = if (index == path.lastIndex) name else "$name  ›"
                isAllCaps = false
                minWidth = 0
                minimumWidth = 0
                isEnabled = index != path.lastIndex
                setOnClickListener {
                    while (path.size > index + 1) path.removeAt(path.lastIndex)
                    load()
                }
            }
            binding.crumbs.addView(crumb)
        }
        binding.crumbScroll.post { binding.crumbScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun chooseSort() {
        val names = intArrayOf(R.string.sort_name, R.string.sort_newest, R.string.sort_size)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.sort_by)
            .setSingleChoiceItems(names.map(::getString).toTypedArray(), sort.ordinal) { dialog, which ->
                sort = EntrySort.entries[which]
                dialog.dismiss()
                render()
            }
            .show()
    }

    private fun forget(root: Uri) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.remove_folder_title)
            .setMessage(R.string.remove_folder_message)
            .setPositiveButton(R.string.remove) { _, _ ->
                runCatching {
                    contentResolver.releasePersistableUriPermission(root, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                render()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun toggle(uri: Uri) {
        if (!selected.remove(uri)) {
            if (selected.size >= ImportActivity.MAX_FILES) return
            selected.add(uri)
        }
        render()
    }

    private inner class Rows : RecyclerView.Adapter<Row>() {
        override fun getItemCount() = shown.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Row(ImportItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Row, position: Int) {
            val entry = shown[position]
            val views = holder.views
            val atStart = tree == null
            holder.job?.cancel()
            views.name.text = entry.name
            views.details.isVisible = !entry.isFolder
            views.details.text = listOfNotNull(
                Formatter.formatShortFileSize(this@BrowseActivity, entry.size),
                DateUtils.getRelativeTimeSpanString(entry.modified).toString().takeIf { entry.modified > 0 }
            ).joinToString(" · ")
            views.check.isVisible = !entry.isFolder
            views.check.isChecked = entry.uri in selected
            val format = FileFormat.of(entry.name).takeIf { it != FileFormat.UNKNOWN }
                ?: FileFormat.entries.firstOrNull { it.mime == entry.mime } ?: FileFormat.UNKNOWN
            views.format.isVisible = !entry.isFolder
            if (!entry.isFolder) views.format.showFormat(format)
            views.image.showPreview()
            when {
                entry.isFolder -> {
                    views.image.scaleType = ImageView.ScaleType.CENTER
                    views.image.setImageResource(R.drawable.ic_folder)
                    views.image.imageTintList = ColorStateList.valueOf(getColor(R.color.hintColor))
                }
                entry.mime.startsWith("image/") -> views.image.load(entry.uri) { error(format.icon) }
                else -> {
                    views.image.showFormatIcon(format)
                    if (entry.thumbnail) holder.job = lifecycleScope.launch {
                        val bitmap: Bitmap? = withContext(Dispatchers.IO) {
                            runCatching {
                                DocumentsContract.getDocumentThumbnail(contentResolver, entry.uri, Point(160, 200), null)
                            }.getOrNull()
                        }
                        if (bitmap != null) {
                            views.image.showPreview()
                            views.image.setImageBitmap(bitmap)
                        }
                    }
                }
            }
            views.root.setOnClickListener {
                when {
                    atStart -> enter(entry.uri)
                    entry.isFolder -> {
                        path.add(entry.id to entry.name)
                        load()
                    }
                    else -> toggle(entry.uri)
                }
            }
            views.root.setOnLongClickListener {
                if (atStart) forget(entry.uri)
                atStart
            }
        }
    }

    private class Row(val views: ImportItemBinding) : RecyclerView.ViewHolder(views.root) {
        var job: Job? = null
    }

    private companion object {
        const val KEY_IDS = "ids"
        const val KEY_NAMES = "names"
        const val KEY_TREE = "tree"
        const val KEY_SORT = "sort"
    }
}
