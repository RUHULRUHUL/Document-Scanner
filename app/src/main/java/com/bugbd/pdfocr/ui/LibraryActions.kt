package com.bugbd.pdfocr.ui

import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.library.LibraryRules
import com.bugbd.pdfocr.library.LibraryStore
import com.bugbd.pdfocr.library.Lock
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.Folder
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.viewmodel.HomeViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/** The questions asked before changing documents or folders. One document or many go the same way. */
class LibraryActions(private val fragment: Fragment) {
    private val context get() = fragment.requireContext()
    private val dao get() = ScannerDB.getInstance(context).scannerDao()
    private val store get() = LibraryStore(context.applicationContext)
    private val viewModel by fragment.activityViewModels<HomeViewModel>()

    private fun launch(block: suspend () -> Unit) {
        fragment.viewLifecycleOwner.lifecycleScope.launch { block() }
    }

    private fun toast(message: String) = Utils.showToast(context, message)

    /** Runs [action] at once, or after the screen lock when any of the documents is locked. */
    fun guard(documents: List<ScanFile>, action: () -> Unit) = launch {
        val folders = dao.allFolders()
        if (documents.any { LibraryRules.locked(it, folders, viewModel.openedFolders) }) {
            Lock.ask(fragment.requireActivity(), action)
        } else {
            action()
        }
    }

    fun favorite(documents: List<ScanFile>) = launch {
        store.favorite(documents, !documents.all { it.favorite })
    }

    fun lock(documents: List<ScanFile>) {
        val on = !documents.all { it.locked }
        if (on && !Lock.available(context)) return toast(context.getString(R.string.set_screen_lock))
        val apply = {
            launch {
                store.lock(documents, on)
                toast(context.getString(if (on) R.string.locked_done else R.string.unlocked_done))
            }
            Unit
        }
        // Taking a lock off needs the owner.
        if (on) apply() else Lock.ask(fragment.requireActivity(), apply)
    }

    private fun ask(title: Int, value: String, hint: Int, onDone: (String) -> Unit) {
        val input = EditText(context).apply {
            setText(value)
            setHint(hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSelection(value.length)
        }
        val margin = context.resources.getDimensionPixelSize(R.dimen.spacing_l)
        val holder = FrameLayout(context).apply {
            setPadding(margin, 0, margin, 0)
            addView(input, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(holder)
            .setPositiveButton(R.string.save) { _, _ -> onDone(input.text.toString().trim()) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun tags(documents: List<ScanFile>) {
        val current = if (documents.size == 1) documents[0].tags else ""
        ask(R.string.tags, current, R.string.tags_hint) { text -> launch { store.tag(documents, text) } }
    }

    /** The name of a folder with the folders around it, such as "School / 2026". */
    private fun path(folder: Folder, folders: List<Folder>) =
        LibraryRules.chain(folder.id, folders).asReversed().joinToString(" / ") { it.name }

    private fun chooseFolder(title: Int, excluded: Set<Int>, onChosen: (Int) -> Unit) = launch {
        val folders = dao.allFolders()
        val targets = folders.filter { it.id !in excluded }.sortedBy { path(it, folders).lowercase() }
        val names = listOf(context.getString(R.string.library_top)) + targets.map { path(it, folders) }
        MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setItems(names.toTypedArray()) { _, which ->
                val id = if (which == 0) 0 else targets[which - 1].id
                // Putting something into, or taking it past, a lock is not a way around it.
                val chain = LibraryRules.chain(id, folders)
                if (chain.any { it.locked && it.id !in viewModel.openedFolders }) {
                    Lock.ask(fragment.requireActivity()) { onChosen(id) }
                } else {
                    onChosen(id)
                }
            }
            .show()
    }

    fun move(documents: List<ScanFile>) = chooseFolder(R.string.move_to, emptySet()) { folder ->
        launch {
            store.move(documents, folder)
            toast(context.getString(R.string.moved_count, documents.size))
        }
    }

    fun copy(documents: List<ScanFile>) = chooseFolder(R.string.copy_to, emptySet()) { folder -> copyInto(documents, folder) }

    fun duplicate(document: ScanFile) = copyInto(listOf(document), document.folderId)

    private fun copyInto(documents: List<ScanFile>, folder: Int) = launch {
        val copied = store.copy(documents, folder)
        toast(
            if (copied == documents.size) context.getString(R.string.copied_count, copied)
            else context.getString(R.string.copy_failed)
        )
    }

    fun trash(documents: List<ScanFile>, onDone: () -> Unit = {}) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.trash_title)
            .setMessage(context.getString(R.string.trash_message, documents.size, LibraryStore.TRASH_DAYS))
            .setPositiveButton(R.string.move_to_trash) { _, _ ->
                launch {
                    store.trash(documents)
                    onDone()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun restore(documents: List<ScanFile>) = launch {
        store.restore(documents)
        toast(context.getString(R.string.restored_count, documents.size))
    }

    fun deleteForever(documents: List<ScanFile>) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.delete_forever)
            .setMessage(context.getString(R.string.delete_forever_message, documents.size))
            .setPositiveButton(R.string.delete) { _, _ -> launch { store.deleteForever(documents) } }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun share(documents: List<ScanFile>) {
        val uris = ArrayList<Uri>()
        documents.forEach { document ->
            runCatching {
                uris += if (document.fileUrl.startsWith("content://")) document.fileUrl.toUri()
                else FileProvider.getUriForFile(context, "${context.packageName}.provider", Utils.getSafeFile(document.fileUrl))
            }
        }
        if (uris.isEmpty()) return toast(context.getString(R.string.file_unreadable))
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        fragment.startActivity(Intent.createChooser(send, context.getString(R.string.share)))
    }

    fun newFolder(parentId: Int) = ask(R.string.new_folder, "", R.string.folder_name) { name ->
        if (name.isNotEmpty()) launch { store.createFolder(name, parentId) }
    }

    /** Rename, move, lock or delete one folder. */
    fun folderMenu(folder: Folder) {
        val items = intArrayOf(
            R.string.option_rename, R.string.move_to,
            if (folder.locked) R.string.unlock else R.string.lock, R.string.delete
        )
        val choose = {
            MaterialAlertDialogBuilder(context)
                .setTitle(folder.name)
                .setItems(items.map { context.getString(it) }.toTypedArray()) { _, which ->
                    when (which) {
                        0 -> ask(R.string.option_rename, folder.name, R.string.folder_name) { name ->
                            if (name.isNotEmpty()) launch { store.updateFolder(folder.copy(name = name)) }
                        }
                        1 -> launch {
                            val inside = LibraryRules.subtree(folder.id, dao.allFolders())
                            chooseFolder(R.string.move_to, inside) { parent ->
                                launch { store.updateFolder(folder.copy(parentId = parent)) }
                            }
                        }
                        2 -> if (!folder.locked && !Lock.available(context)) {
                            toast(context.getString(R.string.set_screen_lock))
                        } else {
                            viewModel.openedFolders.remove(folder.id)
                            launch { store.updateFolder(folder.copy(locked = !folder.locked)) }
                        }
                        3 -> deleteFolder(folder)
                    }
                }
                .show()
            Unit
        }
        // Everything this menu can do to a locked folder needs the owner.
        if (folder.locked) Lock.ask(fragment.requireActivity(), choose) else choose()
    }

    private fun deleteFolder(folder: Folder) {
        MaterialAlertDialogBuilder(context)
            .setTitle(folder.name)
            .setMessage(context.getString(R.string.delete_folder_message, LibraryStore.TRASH_DAYS))
            .setPositiveButton(R.string.delete) { _, _ -> launch { store.deleteFolder(folder) } }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
