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
    val time:Long = 0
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

val pdfOptions = listOf(
    PdfOption(R.string.option_view, R.drawable.ic_file_open_svg),
    PdfOption(R.string.read_text, R.drawable.ic_text_file),
    PdfOption(R.string.option_rename, R.drawable.ic_rename_file),
    PdfOption(R.string.option_edit, R.drawable.ic_file_edit_svg),
    PdfOption(R.string.share, R.drawable.ic_share_svg),
    PdfOption(R.string.option_print, R.drawable.ic_printer_svg),
    PdfOption(R.string.delete, R.drawable.ic_c)
)

val imageOptions = listOf(
    PdfOption(R.string.option_show, R.drawable.ic_show_img),
    PdfOption(R.string.read_text, R.drawable.ic_text_file),
    PdfOption(R.string.option_save_gallery, R.drawable.ic_image_gallary),
    PdfOption(R.string.share, R.drawable.ic_share_svg),
    PdfOption(R.string.delete, R.drawable.ic_c)
)
