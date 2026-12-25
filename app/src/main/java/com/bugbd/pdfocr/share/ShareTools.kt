package com.bugbd.pdfocr.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.DocumentsContract
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.convert.Converter
import com.bugbd.pdfocr.convert.OfficePdf
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.helper.exportDocument
import com.bugbd.pdfocr.helper.writeTextPdf
import com.bugbd.pdfocr.library.LibraryRules
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.pdf.Orientation
import com.bugbd.pdfocr.pdf.PageRender
import com.bugbd.pdfocr.pdf.PaperSize
import com.bugbd.pdfocr.pdf.PdfEngine
import com.bugbd.pdfocr.pdf.PdfFiles
import com.bugbd.pdfocr.pdf.PdfTools
import com.bugbd.pdfocr.ui.Category
import com.bugbd.pdfocr.ui.FileFormat
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** A document as it is listed: its name and where it is. */
data class Item(val name: String, val url: String) {
    val format get() = FileFormat.of(name, url)
    val printable get() = format == FileFormat.PDF || format == FileFormat.TXT || format.category == Category.IMAGE || format.convertible
}

fun ScanFile.asItem() = Item(fileName, fileUrl)

/**
 * Sharing, saving outside the app and printing, for one document or many. Must be constructed while the
 * activity is being created, because it registers a folder picker.
 */
class ShareTools(private val activity: AppCompatActivity, private val tools: PdfTools) {
    /** Kept while the folder picker is open, also when the phone is turned. */
    class Waiting : ViewModel() {
        var items: List<Item> = emptyList()
    }

    private val context get() = activity.applicationContext
    private val waiting by lazy { ViewModelProvider(activity)[Waiting::class.java] }

    private val folderPicker = activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        val items = waiting.items
        waiting.items = emptyList()
        when {
            folder == null -> Unit
            items.isEmpty() -> toast(R.string.try_again)
            else -> save(items) { saveInto(folder, it) }
        }
    }

    // Sharing

    fun share(items: List<Item>) {
        if (items.isEmpty()) return
        val formats = items.map { it.format }
        val all = items.all { it.printable }
        val options = buildList {
            add(SheetOption(R.drawable.ic_documents, R.string.share_files, R.string.share_files_hint) {
                send(items.map(::uriOf), items.map { it.format.mime })
            })
            if (all && formats.any { it != FileFormat.PDF }) {
                add(SheetOption(R.drawable.ic_pdf_img, R.string.share_pdf, R.string.share_pdf_hint) { sharePdf(items, null) })
            }
            if (all && formats.any { it.category != Category.IMAGE }) {
                add(SheetOption(R.drawable.ic_image_gallary, R.string.share_images, R.string.share_images_hint) { shareImages(items) })
            }
            if (formats.all { it == FileFormat.PDF || it == FileFormat.TXT || it.category == Category.IMAGE }) {
                add(SheetOption(R.drawable.ic_text_file, R.string.share_text, R.string.share_text_hint) { shareText(items) })
            }
            if (all) add(SheetOption(R.drawable.ic_lock, R.string.share_locked, R.string.share_locked_hint) {
                tools.askNewPassword(R.string.share_locked, R.string.share_locked_message, R.string.share) { sharePdf(items, it) }
            })
        }
        if (options.size == 1) return options[0].action()
        showOptions(activity, activity.getString(R.string.share), describe(items), options)
    }

    /** What is chosen, with a warning where a PDF of it would leave something out. */
    private fun describe(items: List<Item>): String {
        val names = if (items.size == 1) items[0].name else activity.getString(R.string.selected_count, items.size)
        return if (items.any { it.format.convertible }) names + "\n" + activity.getString(R.string.office_as_pdf_note) else names
    }

    private fun uriOf(item: Item): Uri =
        if (item.url.startsWith("content://")) item.url.toUri() else uriOf(Utils.getSafeFile(item.url))

    private fun uriOf(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)

    /** The documents as open PDFs, asking for passwords where needed. Null when cancelled or not possible. */
    private suspend fun asPdf(items: List<Item>): List<File>? {
        PdfEngine.init(context)
        // Everything that asks nothing is made behind one progress box.
        val ready = tools.work {
            items.map { item ->
                if (item.format == FileFormat.PDF) {
                    PdfFiles.local(context, item.url).takeIf { !PdfEngine.isProtected(it) }
                } else {
                    PdfFiles.temp(context).also { make(item, it) }
                }
            }
        } ?: return null
        return ready.mapIndexed { i, file -> file ?: (tools.open(items[i].name, items[i].url) ?: return null).file }
    }

    private suspend fun make(item: Item, out: File) {
        // Read from where it is: a working copy is named .pdf and would be taken for one.
        if (item.format.category == Category.IMAGE) {
            return PdfEngine.imagesToPdf(context, listOf(uriOf(item)), PaperSize.A4, Orientation.AUTO, 24f, out)
        }
        val source = PdfFiles.local(context, item.url)
        when {
            item.format == FileFormat.TXT -> out.outputStream().use { writeTextPdf(source.readText(), it) }
            else -> OfficePdf.convert(source, item.name.substringAfterLast('.'), out)
        }
    }

    private fun sharePdf(items: List<Item>, password: String?) = activity.lifecycleScope.launch {
        val files = asPdf(items) ?: return@launch
        val made = tools.work {
            val folder = Outgoing.folder(context)
            files.mapIndexed { i, file ->
                Outgoing.free(folder, items[i].name.substringBeforeLast('.'), "pdf").also {
                    if (password == null) file.copyTo(it) else PdfEngine.protect(file, password, it)
                }
            }
        } ?: return@launch
        send(made.map(::uriOf), listOf(FileFormat.PDF.mime))
    }

    private fun shareImages(items: List<Item>) = activity.lifecycleScope.launch {
        val pictures = items.map { it.format.category == Category.IMAGE }
        val others = asPdf(items.filterIndexed { i, _ -> !pictures[i] }) ?: return@launch
        if (tooLong(others) ?: return@launch) return@launch toast(R.string.too_many_pages)
        val made = tools.work {
            val folder = Outgoing.folder(context)
            val next = others.iterator()
            items.flatMapIndexed { i, item ->
                if (pictures[i]) return@flatMapIndexed listOf(uriOf(item))
                val files = mutableListOf<Uri>()
                val name = item.name.substringBeforeLast('.')
                Converter.toImages(next.next(), false, { PdfFiles.temp(context) }) { file, page ->
                    val target = Outgoing.free(folder, "$name-page$page", "jpg")
                    file.copyTo(target)
                    file.delete()
                    files += uriOf(target)
                }
                files
            }
        } ?: return@launch
        send(made, listOf("image/*"))
    }

    /** Short text goes straight into a message; longer text as a file. */
    private fun shareText(items: List<Item>) = activity.lifecycleScope.launch {
        val typed = items.map { it.format == FileFormat.TXT }
        // A picture is read as it is; turning it into a PDF first would only blur it.
        val pdfs = items.filter { it.format == FileFormat.PDF }
        val files = asPdf(pdfs) ?: return@launch
        if (tooLong(files) ?: return@launch) return@launch toast(R.string.too_many_pages)
        val texts = tools.work {
            val next = files.iterator()
            items.mapIndexed { i, item ->
                if (typed[i]) return@mapIndexed PdfFiles.local(context, item.url).readText().trim()
                val source = if (item.format == FileFormat.PDF) Uri.fromFile(next.next()) else uriOf(item)
                val out = PdfFiles.temp(context)
                try {
                    Converter.toText(context, listOf(source), out)
                    out.readText().trim()
                } catch (e: IOException) {
                    if (e.message == "No text found") "" else throw e
                } finally {
                    out.delete()
                }
            }
        } ?: return@launch
        if (texts.all { it.isEmpty() }) return@launch toast(R.string.error_no_text)
        val whole = if (items.size == 1) texts[0]
        else items.indices.filter { texts[it].isNotEmpty() }.joinToString("\n\n") { "${items[it].name}\n\n${texts[it]}" }
        if (whole.length <= MESSAGE_LETTERS) {
            start(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, whole))
        } else {
            val file = tools.work {
                Outgoing.free(Outgoing.folder(context), items[0].name.substringBeforeLast('.'), "txt").also { it.writeText(whole) }
            } ?: return@launch
            send(listOf(uriOf(file)), listOf("text/plain"))
        }
    }

    private suspend fun tooLong(files: List<File>): Boolean? =
        if (files.isEmpty()) false else tools.work { files.sumOf { PdfEngine.pageCount(it) } > Converter.MAX_PAGES }

    private fun send(uris: List<Uri>, mimes: List<String>) {
        val types = mimes.distinct()
        val type = when {
            types.size == 1 -> types[0]
            types.all { it.startsWith("image/") } -> "image/*"
            else -> "*/*"
        }
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        start(intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun start(intent: Intent) = try {
        activity.startActivity(Intent.createChooser(intent, activity.getString(R.string.share)))
    } catch (e: RuntimeException) {
        toast(R.string.pdf_failed)
    }

    // Saving

    /** A copy outside the app: in Downloads, or in any folder the user picks. */
    fun saveCopy(items: List<Item>) {
        val pick = {
            waiting.items = items
            try {
                folderPicker.launch(null)
            } catch (e: android.content.ActivityNotFoundException) {
                toast(R.string.no_app_for_file)
            }
        }
        // Older phones need a storage permission for Downloads; their folder picker does not.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return pick()
        showOptions(
            activity, activity.getString(R.string.save_copy),
            if (items.size == 1) items[0].name else activity.getString(R.string.selected_count, items.size),
            listOf(
                SheetOption(R.drawable.ic_download, R.string.save_downloads, R.string.save_downloads_hint) {
                    save(items) { item ->
                        exportDocument(context, item.name, mimeOf(item)) { out -> open(item).use { it.copyTo(out) } }
                    }
                },
                SheetOption(R.drawable.ic_folder, R.string.save_folder, R.string.save_folder_hint, pick)
            )
        )
    }

    private fun mimeOf(item: Item) = item.format.mime.takeIf { it != "*/*" } ?: "application/octet-stream"

    private fun open(item: Item) = context.contentResolver.openInputStream(uriOf(item)) ?: throw IOException("Cannot open")

    /** One that cannot be saved does not stop the others. */
    private fun save(items: List<Item>, write: (Item) -> Unit) = activity.lifecycleScope.launch {
        val saved = tools.work { items.count { runCatching { write(it) }.isSuccess } } ?: return@launch
        Utils.showToast(
            activity,
            if (saved == items.size) activity.getString(R.string.saved_count, saved)
            else activity.getString(R.string.saved_some, saved, items.size)
        )
    }

    private fun saveInto(tree: Uri, item: Item) {
        val resolver = context.contentResolver
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val target = DocumentsContract.createDocument(resolver, folder, mimeOf(item), item.name)
            ?: throw IOException("Cannot create the file")
        try {
            val out = resolver.openOutputStream(target) ?: throw IOException("Cannot write the file")
            out.use { open(item).use { input -> input.copyTo(it) } }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, target) }
            throw e
        }
    }

    // Printing

    fun choosePrint() = activity.lifecycleScope.launch {
        val dao = ScannerDB.getInstance(context).scannerDao()
        val folders = dao.allFolders()
        val items = dao.allScanFiles().filter { it.deletedAt == 0L && !LibraryRules.locked(it, folders) }
            .sortedByDescending { it.time }.map { it.asItem() }.filter { it.printable }
        if (items.isEmpty()) return@launch toast(R.string.no_documents)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.option_print)
            .setItems(items.map { it.name }.toTypedArray()) { _, which -> print(items[which]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun print(item: Item) {
        activity.lifecycleScope.launch {
            val pdf = asPdf(listOf(item))?.single() ?: return@launch
            val pages = tools.work { PageRender(pdf).use { it.count } } ?: return@launch
            if (pages == 1) return@launch print(item, pdf, pages, 1)
            var perSheet = 1
            val chips = ChipGroup(activity).apply {
                isSingleSelection = true
                isSelectionRequired = true
                Sheets.CHOICES.forEach { choice ->
                    addView(Chip(activity).apply {
                        id = View.generateViewId()
                        text = String.format(resources.configuration.locales[0], "%d", choice)
                        isCheckable = true
                        isChecked = choice == 1
                        setOnClickListener { perSheet = choice }
                    })
                }
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.pages_per_sheet)
                .setMessage(
                    activity.getString(R.string.pages_per_sheet_message) +
                        if (item.format.convertible) "\n\n" + activity.getString(R.string.office_as_pdf_note) else ""
                )
                .setView(tools.padded(chips))
                .setPositiveButton(R.string.next) { _, _ -> print(item, pdf, pages, perSheet) }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun print(item: Item, pdf: File, pages: Int, perSheet: Int) = try {
        val manager = activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val name = item.name.substringBeforeLast('.') + ".pdf"
        // Two or six pages fit best on paper turned sideways; the print screen can change it.
        val paper = PrintAttributes.MediaSize.ISO_A4.let { if (perSheet == 2 || perSheet == 6) it.asLandscape() else it }
        manager.print(
            name, PrintPages(context, name, pdf, pages, perSheet), PrintAttributes.Builder().setMediaSize(paper).build()
        )
        Unit
    } catch (e: Exception) {
        toast(R.string.print_failed)
    }

    private fun toast(message: Int) = Utils.showToast(activity, activity.getString(message))

    private companion object {
        const val MESSAGE_LETTERS = 20_000
    }
}

/** Files made only to be shared. Kept for a day, because the other app may read them later. */
object Outgoing {
    private const val DAY = 24L * 60 * 60 * 1000

    fun folder(context: Context): File {
        val root = File(context.cacheDir, "share")
        val now = System.currentTimeMillis()
        root.listFiles()?.filter { now - it.lastModified() > DAY }?.forEach { it.deleteRecursively() }
        return File(root, now.toString()).apply { mkdirs() }
    }

    fun free(folder: File, name: String, extension: String): File {
        val safe = name.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "document" }
        var file = File(folder, "$safe.$extension")
        var number = 2
        while (file.exists()) file = File(folder, "$safe (${number++}).$extension")
        return file
    }
}
