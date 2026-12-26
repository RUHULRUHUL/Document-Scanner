package com.bugbd.pdfocr.ui

import com.bugbd.pdfocr.settings.AppSettings
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.asFlow
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.bugbd.pdfocr.MainActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.adapter.LibraryAdapter
import com.bugbd.pdfocr.adapter.LibraryItem
import com.bugbd.pdfocr.databinding.FragmentDocumentsBinding
import com.bugbd.pdfocr.library.LibraryRules
import com.bugbd.pdfocr.library.LibraryStore
import com.bugbd.pdfocr.library.Lock
import com.bugbd.pdfocr.library.Sort
import com.bugbd.pdfocr.library.TextIndex
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.Folder
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.share.asItem
import com.bugbd.pdfocr.viewmodel.HomeViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The library: folders, search, filters and selection, and the trash. */
class DocumentsFragment : Fragment() {
    private var binding: FragmentDocumentsBinding? = null
    private val viewModel: HomeViewModel by activityViewModels()
    private val actions = LibraryActions(this)

    private var documents: Library? = null
    private var trashed: Library? = null
    private var folders: List<Folder> = emptyList()
    private val selected = mutableSetOf<Int>()
    private var shown: List<ScanFile> = emptyList()
    private val preferences by lazy { requireContext().getSharedPreferences("library", Context.MODE_PRIVATE) }
    private lateinit var back: OnBackPressedCallback

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentDocumentsBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onDestroyView() {
        (activity as? MainActivity)?.showScanButton(true)
        binding = null
        documents = null
        trashed = null
        selected.clear()
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val views = binding ?: return
        val documentActions = DocumentActions(this)
        val adapter = LibraryAdapter(
            requireContext(),
            onClick = { item ->
                when (item) {
                    is LibraryItem.Directory -> open(item.folder)
                    is LibraryItem.Document -> when {
                        selected.isNotEmpty() || viewModel.inTrash -> toggle(item.file)
                        else -> documentActions.open(item.file)
                    }
                }
            },
            onLongClick = { item ->
                when (item) {
                    is LibraryItem.Directory -> actions.folderMenu(item.folder)
                    is LibraryItem.Document -> toggle(item.file)
                }
            },
            onMore = { item ->
                when (item) {
                    is LibraryItem.Directory -> actions.folderMenu(item.folder)
                    is LibraryItem.Document ->
                        if (viewModel.inTrash) toggle(item.file) else documentActions.show(item.file)
                }
            }
        )
        adapter.grid = preferences.getBoolean(KEY_GRID, false)
        views.documentsRV.layoutManager = GridLayoutManager(requireContext(), if (adapter.grid) 2 else 1)
        views.documentsRV.adapter = adapter

        back = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = goBack()
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)

        views.back.setOnClickListener { goBack() }
        views.sort.setOnClickListener { chooseSort() }
        views.layout.setOnClickListener {
            adapter.grid = !adapter.grid
            (views.documentsRV.layoutManager as GridLayoutManager).spanCount = if (adapter.grid) 2 else 1
            preferences.edit().putBoolean(KEY_GRID, adapter.grid).apply()
            render()
        }
        views.newFolder.setOnClickListener { actions.newFolder(viewModel.folderId) }
        views.trash.setOnClickListener {
            viewModel.inTrash = true
            render()
        }
        views.selectAll.setOnClickListener {
            if (selected.size == shown.size) selected.clear() else selected.addAll(shown.map { it.id })
            render()
        }
        views.emptyTrash.setOnClickListener {
            val all = trashed?.listed.orEmpty()
            actions.guard(all) { actions.deleteForever(all) }
        }

        views.search.setText(viewModel.query)
        views.search.doAfterTextChanged {
            viewModel.query = it.toString()
            render()
        }

        val chips = mapOf(views.chipPdf.id to Category.PDF, views.chipImages.id to Category.IMAGE, views.chipText.id to Category.TEXT, views.chipOffice.id to Category.OFFICE)
        views.filters.check(
            if (viewModel.favoritesOnly) views.chipFavorites.id
            else chips.entries.find { it.value == viewModel.filter }?.key ?: views.chipAll.id
        )
        views.filters.setOnCheckedStateChangeListener { _, checked ->
            viewModel.favoritesOnly = checked.firstOrNull() == views.chipFavorites.id
            viewModel.filter = chips[checked.firstOrNull()]
            render()
        }

        // In the order they are listed, so numbered names follow it.
        fun chosen() = shown.filter { it.id in selected }
        fun run(action: (List<ScanFile>) -> Unit) {
            val files = chosen()
            if (files.isEmpty()) return
            actions.guard(files) {
                action(files)
                selected.clear()
                render()
            }
        }
        views.move.setOnClickListener { run(actions::move) }
        val share = (requireActivity() as MainActivity).share
        views.share.setOnClickListener { run { files -> share.share(files.map { it.asItem() }) } }
        views.saveCopy.setOnClickListener { run { files -> share.saveCopy(files.map { it.asItem() }) } }
        views.moreActions.setOnClickListener { anchor ->
            val more = listOf<Pair<Int, (List<ScanFile>) -> Unit>>(
                R.string.option_rename to { if (it.size == 1) documentActions.rename(it[0]) else actions.rename(it) },
                R.string.copy_to to actions::copy,
                R.string.option_favorite to { actions.favorite(it) },
                R.string.tags to actions::tags,
                R.string.lock_toggle to actions::lock
            )
            PopupMenu(requireContext(), anchor).apply {
                more.forEachIndexed { i, (label, _) -> menu.add(0, i, i, label) }
                setOnMenuItemClickListener {
                    run(more[it.itemId].second)
                    true
                }
            }.show()
        }
        views.delete.setOnClickListener { run { actions.trash(it) } }
        views.restore.setOnClickListener { run(actions::restore) }
        views.deleteForever.setOnClickListener { run(actions::deleteForever) }

        val dao = ScannerDB.getInstance(requireContext()).scannerDao()
        dao.getFolders().observe(viewLifecycleOwner) {
            folders = it
            render()
        }
        var reading: Job? = null
        // Only the newest list counts: an older one, read more slowly, must not replace it.
        viewLifecycleOwner.lifecycleScope.launch {
            dao.getScanFileList().asFlow().collectLatest { all ->
                documents = Library.read(context ?: return@collectLatest, all)
                render()
                // Words inside new scans are read quietly, for search.
                if (reading?.isActive != true && all.any { it.textContent == null }) {
                    val app = requireContext().applicationContext
                    reading = viewLifecycleOwner.lifecycleScope.launch { runCatching { TextIndex.update(app) } }
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            dao.getTrash().asFlow().collectLatest { all ->
                trashed = Library.read(context ?: return@collectLatest, all)
                render()
            }
        }
    }

    private fun open(folder: Folder) {
        val enter = {
            viewModel.folderId = folder.id
            selected.clear()
            render()
        }
        if (folder.locked && folder.id !in viewModel.openedFolders) {
            Lock.ask(requireActivity()) {
                viewModel.openedFolders.add(folder.id)
                enter()
            }
        } else {
            enter()
        }
    }

    private fun goBack() {
        when {
            selected.isNotEmpty() -> selected.clear()
            viewModel.inTrash -> viewModel.inTrash = false
            viewModel.folderId != 0 -> {
                // Leaving a locked folder locks it again.
                viewModel.openedFolders.remove(viewModel.folderId)
                viewModel.folderId = folders.find { it.id == viewModel.folderId }?.parentId ?: 0
            }
        }
        render()
    }

    private fun toggle(file: ScanFile) {
        if (!selected.add(file.id)) selected.remove(file.id)
        render()
    }

    private fun chooseSort() {
        val names = intArrayOf(
            R.string.sort_newest, R.string.sort_oldest, R.string.sort_name, R.string.sort_size, R.string.sort_opened
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.sort_by)
            .setSingleChoiceItems(names.map(::getString).toTypedArray(), sort().ordinal) { dialog, which ->
                preferences.edit().putString(KEY_SORT, Sort.entries[which].name).apply()
                dialog.dismiss()
                render()
            }
            .show()
    }

    private fun sort() = Sort.entries.find { it.name == preferences.getString(KEY_SORT, null) } ?: Sort.NEWEST

    private fun render() {
        val views = binding ?: return
        val trash = viewModel.inTrash
        val library = (if (trash) trashed else documents) ?: return
        if (folders.none { it.id == viewModel.folderId }) viewModel.folderId = 0
        val folder = folders.find { it.id == viewModel.folderId }

        shown = if (trash) library.listed else LibraryRules.visible(
            library.listed, folders, viewModel.folderId, viewModel.query, viewModel.filter,
            viewModel.favoritesOnly, sort(), library.sizes, viewModel.openedFolders
        )
        selected.retainAll(shown.map { it.id }.toSet())
        val selecting = selected.isNotEmpty()

        val plain = !trash && viewModel.query.isBlank() && viewModel.filter == null && !viewModel.favoritesOnly
        val directories = if (!plain) emptyList() else folders.filter { it.parentId == viewModel.folderId }.map { child ->
            val count = documents?.listed.orEmpty().count { it.folderId == child.id } +
                folders.count { it.parentId == child.id }
            LibraryItem.Directory(child, count, child.locked && child.id !in viewModel.openedFolders)
        }
        val items = directories + shown.map {
            LibraryItem.Document(
                it, library.sizes[it.id] ?: 0L, LibraryRules.locked(it, folders, viewModel.openedFolders), it.id in selected
            )
        }
        (views.documentsRV.adapter as LibraryAdapter).submitList(items)

        views.title.text = when {
            selecting -> getString(R.string.selected_count, selected.size)
            trash -> getString(R.string.trash)
            folder != null -> folder.name
            else -> getString(R.string.documents)
        }
        views.back.isVisible = selecting || trash || folder != null
        views.back.setImageResource(if (selecting) R.drawable.baseline_close_24 else R.drawable.baseline_arrow_back_24)
        back.isEnabled = views.back.isVisible
        val browsing = !selecting && !trash
        listOf(views.sort, views.layout, views.newFolder, views.trash).forEach { it.isVisible = browsing }
        views.layout.setImageResource(
            if ((views.documentsRV.adapter as LibraryAdapter).grid) R.drawable.ic_view_list else R.drawable.ic_view_grid
        )
        views.selectAll.isVisible = selecting
        views.emptyTrash.isVisible = trash && !selecting && shown.isNotEmpty()
        views.searchBox.isVisible = !trash
        views.filterScroll.isVisible = !trash
        views.bar.isVisible = selecting
        (requireActivity() as MainActivity).showScanButton(!selecting)
        listOf(views.share, views.saveCopy, views.move, views.delete, views.moreActions)
            .forEach { it.isVisible = !trash }
        views.restore.isVisible = trash
        views.deleteForever.isVisible = trash

        views.loading.isVisible = false
        views.notice.isVisible = trash || library.unreadable > 0
        views.notice.text =
            if (trash) trashNote(requireContext())
            else getString(R.string.unreadable_documents, library.unreadable)
        views.emptyState.root.isVisible = items.isEmpty()
        val empty = plain && folder == null
        views.emptyState.message.setText(
            when {
                trash -> R.string.trash_empty
                empty -> R.string.no_documents
                else -> R.string.nothing_here
            }
        )
        views.emptyState.action.isVisible = empty
        views.emptyState.action.setOnClickListener { (requireActivity() as MainActivity).actions.scanPdf() }
    }

    private companion object {
        const val KEY_SORT = "sort"
        const val KEY_GRID = "grid"
    }
}

private fun trashNote(context: android.content.Context): String {
    val days = AppSettings(context).trashDays
    return if (days == 0) context.getString(R.string.trash_note_kept) else context.getString(R.string.trash_note, days)
}
