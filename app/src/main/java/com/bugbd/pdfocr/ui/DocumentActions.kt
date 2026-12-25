package com.bugbd.pdfocr.ui

import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.LanguageSelectedActivity
import com.bugbd.pdfocr.MainActivity
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.editor.Project
import com.bugbd.pdfocr.ScanDetailsActivity
import com.bugbd.pdfocr.bottom_sheet.BottomSheetForImage
import com.bugbd.pdfocr.bottom_sheet.MyBottomSheetFragment
import com.bugbd.pdfocr.helper.*
import com.bugbd.pdfocr.helper.Utils.Companion.saveImageToGallery
import com.bugbd.pdfocr.helper.Utils.Companion.showRenameDialog
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.model.officeOptions
import com.bugbd.pdfocr.model.pdfOptions
import com.bugbd.pdfocr.model.plainOptions
import com.bugbd.pdfocr.model.textOptions
import com.bugbd.pdfocr.pdf.PdfAction
import com.bugbd.pdfocr.pdf.PdfViewerActivity
import com.bugbd.pdfocr.share.asItem
import com.bumptech.glide.Glide
import io.getstream.photoview.dialog.PhotoViewDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What can be done with a listed document. Shared by Home and Documents. */
class DocumentActions(private val fragment: Fragment) {
    private val dao get() = ScannerDB.getInstance(requireContext()).scannerDao()
    private val viewLifecycleOwner get() = fragment.viewLifecycleOwner
    private fun requireContext() = fragment.requireContext()
    private fun getString(id: Int, vararg args: Any) = fragment.getString(id, *args)

    private val library = LibraryActions(fragment)
    private val share get() = (fragment.requireActivity() as MainActivity).share

    /** What the options button offers. */
    fun show(it: ScanFile) = library.guard(listOf(it)) { showOptions(it) }

    /** A tap opens the document. */
    fun open(document: ScanFile) = library.guard(listOf(document)) { view(document) }

    private fun showOptions(it: ScanFile) {
            val format = FileFormat.of(it.fileName, it.fileUrl)
            if (format.category == Category.IMAGE) {
                BottomSheetForImage { selectedOption ->
                    when (selectedOption) {
                        R.string.share -> share.share(listOf(it.asItem()))

                        R.string.save_copy -> share.saveCopy(listOf(it.asItem()))

                        R.string.option_print -> share.print(it.asItem())

                        R.string.option_rename -> rename(it)

                        R.string.option_save_gallery -> exportImage(it)

                        R.string.delete -> library.trash(listOf(it))

                        R.string.option_favorite -> library.favorite(listOf(it))

                        R.string.tags -> library.tags(listOf(it))

                        R.string.move_to -> library.move(listOf(it))

                        R.string.duplicate -> library.duplicate(it)

                        R.string.lock_toggle -> library.lock(listOf(it))

                        R.string.read_text -> readText(it)

                        R.string.option_show -> {
                            PhotoViewDialog.Builder(context = requireContext(), images = listOf(it.fileUrl)) { imageView, url ->
                                Glide.with(fragment).load(url).into(imageView)
                            }.build().show()
                        }
                    }
                }.show(fragment.requireActivity().supportFragmentManager, "BottomSheetForImage")
            } else {
                val options = when {
                    format == FileFormat.PDF -> pdfOptions
                    format == FileFormat.TXT -> textOptions
                    format.convertible -> officeOptions
                    else -> plainOptions
                }
                MyBottomSheetFragment(options) { selectedOption ->
                    when (selectedOption) {
                        R.string.option_rename -> rename(it)

                        R.string.option_edit -> {
                            // Scans made here keep their pages and open in our editor.
                            val project = Project.of(requireContext(), it.id)
                            when {
                                project != null -> (fragment.requireActivity() as MainActivity).actions.edit(project)
                                isTextFile(it) -> editTextFile(it)
                                else -> (fragment.requireActivity() as MainActivity).pdfTools.run(PdfAction.EDIT, it.fileName, it.fileUrl)
                            }
                        }

                        R.string.open -> view(it)

                        R.string.read_text -> if (isTextFile(it)) editTextFile(it) else readText(it)

                        R.string.share -> share.share(listOf(it.asItem()))

                        R.string.save_copy -> share.saveCopy(listOf(it.asItem()))

                        R.string.convert_to_pdf ->
                            (fragment.requireActivity() as MainActivity).pdfTools.officeToPdf(it.fileName, it.fileUrl)

                        R.string.option_print -> share.print(it.asItem())

                        R.string.delete -> library.trash(listOf(it))

                        R.string.option_favorite -> library.favorite(listOf(it))

                        R.string.tags -> library.tags(listOf(it))

                        R.string.move_to -> library.move(listOf(it))

                        R.string.duplicate -> library.duplicate(it)

                        R.string.lock_toggle -> library.lock(listOf(it))
                    }
                }.show(fragment.requireActivity().supportFragmentManager, "PdfOptionsBottomSheet")
            }
    }

    private fun readText(document: ScanFile) {
        val input = if (document.fileUrl.startsWith("content://")) document.fileUrl.toUri()
        else (DocumentStore.fileFor(requireContext(), document.fileUrl) ?: Utils.getSafeFile(document.fileUrl)).toUri()
        fragment.startActivity(
            Intent(requireContext(), LanguageSelectedActivity::class.java)
                .putExtra(LanguageSelectedActivity.EXTRA_INPUT, input.toString())
        )
    }

    private companion object {
        const val MAX_EDITABLE_CHARS = 200_000
    }

    private fun isTextFile(file: ScanFile) = FileFormat.of(file.fileName, file.fileUrl) == FileFormat.TXT

    private fun editTextFile(file: ScanFile) {
        viewLifecycleOwner.lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    requireContext().contentResolver.openInputStream(file.fileUrl.toUri())
                        ?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            when {
                text == null -> Utils.showToast(requireContext(), getString(R.string.file_unreadable))
                // Too large to hand to another screen safely.
                text.length > MAX_EDITABLE_CHARS -> view(file)
                else -> fragment.startActivity(
                    Intent(requireContext(), ScanDetailsActivity::class.java)
                        .putExtra(ScanDetailsActivity.EXTRA_TEXT, text)
                )
            }
        }
    }

    /** Opens the newest document of this name, as listed in the scan history. */
    fun viewByName(name: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            val file = dao.allScanFiles().filter { it.fileName == name && it.deletedAt == 0L }.maxByOrNull { it.time }
            if (file == null) Utils.showToast(requireContext(), getString(R.string.document_gone))
            else open(file)
        }
    }

    private fun view(file: ScanFile) {
        fragment.viewLifecycleOwner.lifecycleScope.launch { dao.setOpened(file.id, System.currentTimeMillis()) }
        if (FileFormat.of(file.fileName, file.fileUrl) == FileFormat.PDF) {
            fragment.startActivity(PdfViewerActivity.intent(requireContext(), file.fileName, file.fileUrl))
            return
        }
        val intent = Intent(Intent.ACTION_VIEW)
        val uri = if (file.fileUrl.startsWith("content://")) {
            file.fileUrl.toUri()
        } else {
            val fileToOpen = Utils.getSafeFile(file.fileUrl)
            FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.provider",
                fileToOpen
            )
        }
        intent.setDataAndType(uri, mimeTypeFor(file.fileName))
        intent.flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NO_HISTORY

        try {
            requireContext().startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), R.string.no_app_for_file, Toast.LENGTH_SHORT).show()
        }
    }

    private fun exportImage(document: ScanFile) {
        val file = DocumentStore.fileFor(requireContext(), document.fileUrl) ?: Utils.getSafeFile(document.fileUrl)
        saveImageToGallery(requireContext(), file)
    }

    fun rename(document: ScanFile) {
        showRenameDialog(requireContext(), document.fileName) { name ->
            val renamed = DocumentStore.rename(requireContext(), document, name)
            if (renamed == null) {
                Utils.showToast(requireContext(), getString(R.string.rename_failed))
            } else {
                viewLifecycleOwner.lifecycleScope.launch {
                    dao.updateScanFile(renamed)
                    Utils.showToast(requireContext(), getString(R.string.renamed))
                }
            }
        }
    }
}
