package com.bugbd.pdfocr.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.bugbd.pdfocr.R
import java.io.Serializable


@Entity
data class ScanModel(
    @PrimaryKey(autoGenerate = true)
    var id: Int = 0,
    val type: String="",
    var scanValue: String="",
    var time:Long = 0,
    var image:String = ""
): Serializable

@Entity
data class ScanFile(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val fileName: String="",
    val fileUrl: String="",
    val filePath: String = "",
    val time:Long = 0,
    /** 0 is the top of the library. */
    val folderId: Int = 0,
    val tags: String = "",
    val favorite: Boolean = false,
    val locked: Boolean = false,
    /** When it was moved to the trash; 0 while it is in the library. */
    val deletedAt: Long = 0,
    val openedAt: Long = 0,
    /** The words inside it, for search; null until they have been read. */
    val textContent: String? = null
)

@Entity
data class Folder(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val name: String = "",
    val parentId: Int = 0,
    val locked: Boolean = false
)

data class WidgetData(
    var title: String = "",
    var description: String = "",
    var time:Long = 0
)


data class CommonModel(
    var text: String = "",
)
data class WifiModel(
    var ssid: String = "",
    var type: String = "",
    var password: String = "",
)

data class SmsModel(
    var phone: String = "",
    var text: String = "",
)
data class BarCodeModel(
    var text: String = "",
    var format: String = "",
)

private val libraryOptions = listOf(
    PdfOption(R.string.option_favorite, R.drawable.ic_star),
    PdfOption(R.string.tags, R.drawable.ic_tag),
    PdfOption(R.string.move_to, R.drawable.ic_move),
    PdfOption(R.string.duplicate, R.drawable.ic_content_copy),
    PdfOption(R.string.lock_toggle, R.drawable.ic_lock)
)

val pdfOptions: List<PdfOption> = listOf(
    PdfOption(R.string.open, R.drawable.ic_view),
    PdfOption(R.string.read_text, R.drawable.ic_text_file),
    PdfOption(R.string.option_rename, R.drawable.ic_rename_file),
    PdfOption(R.string.option_edit, R.drawable.ic_edit),
    PdfOption(R.string.share, R.drawable.baseline_share_24),
    PdfOption(R.string.save_copy, R.drawable.ic_download),
    PdfOption(R.string.option_print, R.drawable.ic_printer_svg),
    PdfOption(R.string.delete, R.drawable.ic_delete)
) + libraryOptions

val officeOptions: List<PdfOption> = listOf(
    PdfOption(R.string.open, R.drawable.ic_view),
    PdfOption(R.string.option_rename, R.drawable.ic_rename_file),
    PdfOption(R.string.convert_to_pdf, R.drawable.ic_pdf_img),
    PdfOption(R.string.share, R.drawable.baseline_share_24),
    PdfOption(R.string.save_copy, R.drawable.ic_download),
    PdfOption(R.string.option_print, R.drawable.ic_printer_svg),
    PdfOption(R.string.delete, R.drawable.ic_delete)
) + libraryOptions

val textOptions: List<PdfOption> = listOf(
    PdfOption(R.string.open, R.drawable.ic_view),
    PdfOption(R.string.option_edit, R.drawable.ic_edit),
    PdfOption(R.string.option_rename, R.drawable.ic_rename_file),
    PdfOption(R.string.share, R.drawable.baseline_share_24),
    PdfOption(R.string.save_copy, R.drawable.ic_download),
    PdfOption(R.string.option_print, R.drawable.ic_printer_svg),
    PdfOption(R.string.delete, R.drawable.ic_delete)
) + libraryOptions

/** A file that can only be opened elsewhere: an older Office format, or one of no known kind. */
val plainOptions: List<PdfOption> = officeOptions.filterNot { it.title == R.string.convert_to_pdf || it.title == R.string.option_print }

val imageOptions: List<PdfOption> = listOf(
    PdfOption(R.string.option_show, R.drawable.ic_view),
    PdfOption(R.string.read_text, R.drawable.ic_text_file),
    PdfOption(R.string.option_rename, R.drawable.ic_rename_file),
    PdfOption(R.string.share, R.drawable.baseline_share_24),
    PdfOption(R.string.option_save_gallery, R.drawable.ic_save),
    PdfOption(R.string.save_copy, R.drawable.ic_download),
    PdfOption(R.string.option_print, R.drawable.ic_printer_svg),
    PdfOption(R.string.delete, R.drawable.ic_delete)
) + libraryOptions
