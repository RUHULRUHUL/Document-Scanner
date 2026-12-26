package com.bugbd.pdfocr.pdf

import com.bugbd.pdfocr.settings.AppSettings
import android.net.Uri
import android.provider.OpenableColumns
import android.text.InputType
import android.text.format.Formatter
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.convert.Converter
import com.bugbd.pdfocr.convert.OfficePdf
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.helper.mimeTypeFor
import com.bugbd.pdfocr.pdfedit.EditTool
import com.bugbd.pdfocr.pdfedit.PdfEditActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/** A PDF ready to be worked on: always a readable file, even when the original has a password. */
data class OpenPdf(val name: String, val file: File, val wasProtected: Boolean, val original: File)

enum class PdfAction(val label: Int, val icon: Int, val group: Int = R.string.pdf_tools) {
    EDIT(R.string.pdf_edit, R.drawable.ic_edit, R.string.group_edit),
    SIGN(R.string.pdf_sign, R.drawable.ic_signature, R.string.group_edit),
    REDACT(R.string.pdf_redact, R.drawable.ic_redact, R.string.group_edit),
    FORM(R.string.pdf_form, R.drawable.ic_form, R.string.group_edit),
    MERGE(R.string.pdf_merge, R.drawable.ic_merge),
    PAGES(R.string.pdf_pages, R.drawable.ic_pages),
    COMPRESS(R.string.pdf_compress, R.drawable.ic_compress),
    PROTECT(R.string.pdf_protect, R.drawable.ic_lock),
    UNLOCK(R.string.pdf_unlock, R.drawable.ic_unlock),
    WATERMARK(R.string.pdf_watermark, R.drawable.ic_watermark),
    NUMBERS(R.string.pdf_numbers, R.drawable.ic_page_numbers),
    DETAILS(R.string.pdf_details, R.drawable.ic_info),
    IMAGES(R.string.pdf_from_images, R.drawable.ic_add_images),
    TO_WORD(R.string.to_word, R.drawable.ic_doc_word, R.string.group_convert),
    TO_EXCEL(R.string.to_excel, R.drawable.ic_doc_excel, R.string.group_convert),
    TO_SLIDES(R.string.to_slides, R.drawable.ic_doc_slides, R.string.group_convert),
    TO_JPG(R.string.to_jpg, R.drawable.ic_image_gallary, R.string.group_convert),
    TO_PNG(R.string.to_png, R.drawable.ic_png, R.string.group_convert),
    TO_TEXT(R.string.to_text, R.drawable.ic_text_file, R.string.group_convert),
    LONG_IMAGE(R.string.to_long_image, R.drawable.ic_long_image, R.string.group_convert),
    OFFICE_TO_PDF(R.string.office_to_pdf, R.drawable.ic_pdf_img, R.string.group_convert);

    /** Pictures can be turned into these directly, without making a PDF first. */
    val takesPictures get() = this == TO_WORD || this == TO_EXCEL

    /** What the PDF editor starts with, for the tools that are part of it. */
    val editTool get() = when (this) {
        EDIT -> EditTool.MOVE
        SIGN -> EditTool.SIGN
        REDACT -> EditTool.REDACT
        FORM -> EditTool.FORM
        else -> null
    }
}

/**
 * The dialogs behind each PDF tool. Every one saves a new document. Must be constructed while the
 * activity is being created, because it registers a picker.
 */
class PdfTools(private val activity: AppCompatActivity) {
    private val context get() = activity.applicationContext

    private val imagePicker =
        activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) {
            if (it.isNotEmpty()) imageOptions(it)
        }

    private var picturesFor = PdfAction.TO_WORD

    private val picturePicker =
        activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) {
            if (it.isNotEmpty()) toOffice(picturesFor, it, "Pictures_${System.currentTimeMillis()}.pdf")
        }

    private val officePicker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) officeToPdf(shownName(uri), uri.toString())
    }

    /** Starts a tool, asking which document it is for. */
    fun start(action: PdfAction) {
        PdfEngine.init(context)
        if (action == PdfAction.IMAGES) {
            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            return
        }
        if (action == PdfAction.OFFICE_TO_PDF) {
            officePicker.launch(OFFICE_TYPES)
            return
        }
        activity.lifecycleScope.launch {
            val documents = PdfFiles.library(context)
            if (documents.isEmpty() && action.takesPictures) return@launch pickPictures(action)
            if (documents.isEmpty()) return@launch toast(R.string.pdf_none)
            val names = documents.map { it.fileName }.toTypedArray<CharSequence>()
            if (action == PdfAction.MERGE) {
                // Kept in the order they are ticked, which is the order they are joined in.
                val order = mutableListOf<Int>()
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.pdf_merge_choose)
                    .setMultiChoiceItems(names, null) { _, which, checked ->
                        if (checked) order.add(which) else order.remove(which)
                    }
                    .setPositiveButton(R.string.next) { _, _ ->
                        if (order.size < 2) toast(R.string.pdf_merge_two)
                        else activity.lifecycleScope.launch { merge(order.map { documents[it].fileName to documents[it].fileUrl }) }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            } else {
                MaterialAlertDialogBuilder(activity)
                    .setTitle(action.label)
                    .setItems(names) { _, which -> run(action, documents[which].fileName, documents[which].fileUrl) }
                    .setNegativeButton(R.string.cancel, null)
                    .apply {
                        if (action.takesPictures) setNeutralButton(R.string.from_pictures) { _, _ -> pickPictures(action) }
                    }
                    .show()
            }
        }
    }

    private fun pickPictures(action: PdfAction) {
        picturesFor = action
        picturePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    /** Runs a tool on a known document. */
    fun run(action: PdfAction, name: String, url: String) {
        action.editTool?.let {
            activity.startActivity(PdfEditActivity.intent(activity, name, url, it))
            return
        }
        PdfEngine.init(context)
        activity.lifecycleScope.launch {
            val pdf = open(name, url) ?: return@launch
            when (action) {
                PdfAction.PAGES, PdfAction.MERGE ->
                    activity.startActivity(PageOrganizerActivity.intent(activity, listOf(pdf.file), pdf.name))
                PdfAction.COMPRESS -> compress(pdf)
                PdfAction.PROTECT -> protect(pdf)
                PdfAction.UNLOCK -> unlock(pdf)
                PdfAction.WATERMARK -> watermark(pdf)
                PdfAction.NUMBERS -> confirm(R.string.pdf_numbers, R.string.pdf_numbers_message) {
                    make(pdf, "numbered") { PdfEngine.stamp(pdf.file, null, true, it) }
                }
                PdfAction.DETAILS -> details(pdf)
                PdfAction.TO_WORD, PdfAction.TO_EXCEL -> toOffice(action, listOf(Uri.fromFile(pdf.file)), pdf.name)
                PdfAction.TO_SLIDES -> limits(R.string.to_slides, R.string.to_slides_message) {
                    convert(pdf.name, "pptx") { Converter.toSlides(pdf.file, it) }
                }
                PdfAction.TO_TEXT -> limits(action.label, R.string.to_text_message) {
                    convert(pdf.name, "txt") { Converter.toText(context, listOf(Uri.fromFile(pdf.file)), it) }
                }
                PdfAction.TO_JPG -> limits(action.label, R.string.to_images_message) { toImages(pdf, false) }
                PdfAction.TO_PNG -> limits(action.label, R.string.to_images_message) { toImages(pdf, true) }
                PdfAction.LONG_IMAGE -> limits(action.label, R.string.to_long_image_message) {
                    convert(pdf.name, "jpg") { Converter.toLongImage(pdf.file, it) }
                }
                PdfAction.IMAGES, PdfAction.OFFICE_TO_PDF,
                PdfAction.EDIT, PdfAction.SIGN, PdfAction.REDACT, PdfAction.FORM -> Unit
            }
        }
    }

    /** Word or Excel from a PDF or pictures, after saying what will and will not be kept. */
    private fun toOffice(action: PdfAction, sources: List<Uri>, name: String) {
        PdfEngine.init(context)
        val word = action == PdfAction.TO_WORD
        limits(action.label, if (word) R.string.to_word_message else R.string.to_excel_message) {
            convert(name, if (word) "docx" else "xlsx") {
                if (word) Converter.toWord(context, sources, it) else Converter.toExcel(context, sources, it)
            }
        }
    }

    fun officeToPdf(name: String, url: String) {
        limits(R.string.office_to_pdf, R.string.office_to_pdf_message) {
            convert(name, "pdf") { out ->
                val extension = name.substringAfterLast('.', "")
                OfficePdf.convert(PdfFiles.local(context, url), extension, out)
            }
        }
    }

    private fun shownName(uri: Uri): String = runCatching {
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: "Document"

    private fun convert(name: String, extension: String, write: suspend (File) -> Unit) {
        activity.lifecycleScope.launch {
            saved(work {
                val out = PdfFiles.temp(context)
                write(out)
                PdfFiles.save(context, out, "${name.substringBeforeLast('.')}.$extension")
            })
        }
    }

    private fun toImages(pdf: OpenPdf, png: Boolean) {
        val extension = if (png) "png" else "jpg"
        activity.lifecycleScope.launch {
            val made = work {
                Converter.toImages(pdf.file, png, { PdfFiles.temp(context) }) { file, page ->
                    PdfFiles.save(context, file, "${pdf.name.substringBeforeLast('.')}-page$page.$extension")
                }
            } ?: return@launch
            Utils.showToast(activity, activity.getString(R.string.pdf_split_done, made))
        }
    }

    private suspend fun merge(documents: List<Pair<String, String>>) {
        val files = documents.map { (name, url) -> (open(name, url) ?: return).file }
        activity.startActivity(PageOrganizerActivity.intent(activity, files, documents.first().first, merged = true))
    }

    /** Asks for the password when there is one. Null when cancelled or unreadable. */
    suspend fun open(name: String, url: String): OpenPdf? {
        PdfEngine.init(context)
        val source = work { PdfFiles.local(context, url) } ?: return null
        val protected = work { PdfEngine.isProtected(source) } ?: return null
        if (!protected) return OpenPdf(name, source, false, source)

        // Some files only restrict editing and open without any password.
        var password = ""
        var wrong = false
        while (true) {
            val plain = PdfFiles.temp(context)
            val opened = work { PdfEngine.unlock(source, password, plain) } ?: return null
            if (opened) return OpenPdf(name, plain, true, source)
            password = askPassword(name, wrong) ?: return null
            wrong = true
        }
    }

    private suspend fun askPassword(name: String, wrong: Boolean): String? = suspendCancellableCoroutine { done ->
        val (layout, input) = field(R.string.password, "", true)
        layout.error = activity.getString(R.string.pdf_wrong_password).takeIf { wrong }
        MaterialAlertDialogBuilder(activity)
            .setTitle(name)
            .setMessage(R.string.pdf_password_needed)
            .setView(padded(layout))
            .setPositiveButton(R.string.option_view) { _, _ -> done.resume(input.text.toString()) }
            .setNegativeButton(R.string.cancel) { _, _ -> done.resume(null) }
            .setOnCancelListener { done.resume(null) }
            .show()
    }

    private fun protect(pdf: OpenPdf) =
        askNewPassword(R.string.pdf_protect, R.string.pdf_protect_message, R.string.save) { value ->
            make(pdf, "protected") { PdfEngine.protect(pdf.file, value, it) }
        }

    /** Asks for a password twice, so a typing mistake does not lock anyone out. */
    fun askNewPassword(title: Int, message: Int, button: Int, onChosen: (String) -> Unit) {
        val (first, password) = field(R.string.password, "", true)
        val (second, again) = field(R.string.pdf_password_again, "", true)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setView(padded(first, second))
            .setPositiveButton(button, null)
            .setNegativeButton(R.string.cancel, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = password.text.toString()
            first.error = activity.getString(R.string.pdf_password_short).takeIf { value.length < 4 }
            second.error = activity.getString(R.string.pdf_password_differs).takeIf { value != again.text.toString() }
            if (first.error == null && second.error == null) {
                dialog.dismiss()
                onChosen(value)
            }
        }
    }

    private fun unlock(pdf: OpenPdf) {
        if (!pdf.wasProtected) return toast(R.string.pdf_not_protected)
        // Opening it already took the password off the working copy.
        make(pdf, "unlocked") { pdf.file.copyTo(it, overwrite = true) }
    }

    private fun watermark(pdf: OpenPdf) {
        val (layout, input) = field(R.string.pdf_watermark_text, "", false)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pdf_watermark)
            .setView(padded(layout))
            .setPositiveButton(R.string.save) { _, _ ->
                val text = input.text.toString().trim().take(60)
                if (text.isNotEmpty()) make(pdf, "watermark") { PdfEngine.stamp(pdf.file, text, false, it) }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun details(pdf: OpenPdf) {
        activity.lifecycleScope.launch {
            val info = work { PdfEngine.info(pdf.file) } ?: return@launch
            val fields = listOf(
                field(R.string.pdf_title, info.title, false), field(R.string.pdf_author, info.author, false),
                field(R.string.pdf_subject, info.subject, false), field(R.string.pdf_keywords, info.keywords, false)
            )
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.pdf_details)
                .setView(padded(*fields.map { it.first }.toTypedArray()))
                .setPositiveButton(R.string.save) { _, _ ->
                    val values = fields.map { it.second.text.toString().trim() }
                    make(pdf, "details") {
                        PdfEngine.setInfo(pdf.file, PdfInfo(values[0], values[1], values[2], values[3]), it)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun compress(pdf: OpenPdf) {
        val levels = arrayOf(R.string.pdf_small, R.string.pdf_balanced, R.string.pdf_best)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pdf_compress)
            .setSingleChoiceItems(
                levels.map { activity.getString(it) }.toTypedArray(), AppSettings(context).compression.ordinal
            ) { dialog, which ->
                dialog.dismiss()
                activity.lifecycleScope.launch {
                    val out = PdfFiles.temp(context)
                    work { PdfEngine.compress(pdf.file, Compression.entries[which], out) } ?: return@launch
                    preview(pdf, out)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Both sizes are shown before anything is saved. */
    private fun preview(pdf: OpenPdf, result: File) {
        val before = pdf.original.length()
        val after = result.length()
        val smaller = after < before * 0.95
        fun size(bytes: Long) = Formatter.formatShortFileSize(activity, bytes)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pdf_compress)
            .setMessage(
                if (smaller) activity.getString(R.string.pdf_sizes, size(before), size(after), (100 - after * 100 / before).toInt())
                else activity.getString(R.string.pdf_no_gain)
            )
            .setNegativeButton(if (smaller) R.string.cancel else R.string.done, null)
        if (smaller) dialog.setPositiveButton(R.string.save) { _, _ ->
            activity.lifecycleScope.launch { saved(work { PdfFiles.save(context, result, PdfFiles.newName(pdf.name, "small")) }) }
        }
        dialog.show()
    }

    private fun imageOptions(images: List<Uri>) {
        var size = AppSettings(context).pageSize
        var facing = Orientation.AUTO
        var margin = 24f
        val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fun group(title: Int, labels: List<Int>, selected: Int, onPick: (Int) -> Unit) {
            content.addView(android.widget.TextView(activity).apply {
                setText(title)
                androidx.core.widget.TextViewCompat.setTextAppearance(this, R.style.TextAppearance_App_Section)
            })
            val chips = com.google.android.material.chip.ChipGroup(activity).apply {
                isSingleSelection = true
                isSelectionRequired = true
            }
            labels.forEachIndexed { i, label ->
                chips.addView(com.google.android.material.chip.Chip(activity).apply {
                    id = android.view.View.generateViewId()
                    setText(label)
                    isCheckable = true
                    isChecked = i == selected
                    setOnClickListener { onPick(i) }
                })
            }
            content.addView(chips)
        }
        group(R.string.pdf_page_size, listOf(R.string.pdf_a4, R.string.pdf_letter, R.string.pdf_fit), size.ordinal) { size = PaperSize.entries[it] }
        group(R.string.pdf_orientation, listOf(R.string.pdf_auto, R.string.pdf_portrait, R.string.pdf_landscape), 0) {
            facing = Orientation.entries[it]
        }
        group(R.string.pdf_margins, listOf(R.string.pdf_margin_none, R.string.pdf_margin_small, R.string.pdf_margin_large), 1) {
            margin = listOf(0f, 24f, 56f)[it]
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.pdf_from_images_count, images.size))
            .setView(padded(content))
            .setPositiveButton(R.string.save) { _, _ ->
                activity.lifecycleScope.launch {
                    val out = PdfFiles.temp(context)
                    saved(work {
                        PdfEngine.imagesToPdf(context, images, size, facing, margin, out)
                        PdfFiles.save(context, out, "Images_${System.currentTimeMillis()}.pdf")
                    })
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirm(title: Int, message: Int, action: () -> Unit) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.save) { _, _ -> action() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Says what the result can and cannot do before any conversion starts. */
    private fun limits(title: Int, message: Int, action: () -> Unit) {
        MaterialAlertDialogBuilder(activity)
            .setIcon(R.drawable.ic_warning)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.convert_continue) { _, _ -> action() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun make(pdf: OpenPdf, suffix: String, write: (File) -> Unit) {
        activity.lifecycleScope.launch {
            saved(work {
                val out = PdfFiles.temp(context)
                write(out)
                PdfFiles.save(context, out, PdfFiles.newName(pdf.name, suffix))
            })
        }
    }

    fun saved(name: String?) {
        if (name != null) Utils.showToast(activity, activity.getString(R.string.pdf_saved_as, name))
    }

    /** Runs [block] off the main thread behind a progress box; failures are told, not thrown. */
    suspend fun <T : Any> work(block: suspend () -> T): T? {
        val bar = LinearProgressIndicator(activity).apply { isIndeterminate = true }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pdf_working)
            .setView(padded(bar))
            .setCancelable(false)
            .show()
        return try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast(R.string.pdf_failed)
            null
        } catch (e: OutOfMemoryError) {
            toast(R.string.pdf_failed)
            null
        } finally {
            if (dialog.isShowing && !activity.isDestroyed) dialog.dismiss()
        }
    }

    fun field(hint: Int, value: String, secret: Boolean): Pair<TextInputLayout, TextInputEditText> {
        val layout = TextInputLayout(activity).apply {
            setHint(hint)
            if (secret) endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        }
        val input = TextInputEditText(layout.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or
                if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(value)
        }
        layout.addView(input)
        // Android shows password boxes, and so their labels, in typewriter letters.
        layout.typeface = android.graphics.Typeface.DEFAULT
        return layout to input
    }

    fun padded(vararg views: android.view.View): ScrollView {
        val space = activity.resources.getDimensionPixelSize(R.dimen.spacing_l)
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space / 2, space, 0)
        }
        views.forEach { column.addView(it, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        return ScrollView(activity).apply { addView(column) }
    }

    private fun toast(message: Int) = Utils.showToast(activity, activity.getString(message))

    private companion object {
        val OFFICE_TYPES = arrayOf("docx", "xlsx", "pptx").map { mimeTypeFor("a.$it") }.toTypedArray()
    }
}
