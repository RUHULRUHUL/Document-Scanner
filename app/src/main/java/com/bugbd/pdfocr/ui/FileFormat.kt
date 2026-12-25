package com.bugbd.pdfocr.ui

import com.bugbd.pdfocr.R

/**
 * The one place that decides what a file is: its label, icon, colour and MIME type.
 * Every list, badge and share intent asks here, so they cannot disagree.
 */
enum class FileFormat(
    val label: String,
    val icon: Int,
    val color: Int,
    val mime: String,
    val category: Category?,
    private vararg val extensions: String
) {
    PDF("PDF", R.drawable.ic_pdf_img, R.color.format_pdf, "application/pdf", Category.PDF, "pdf"),
    TXT("TXT", R.drawable.ic_text_file, R.color.format_text, "text/plain", Category.TEXT, "txt"),
    DOC("DOC", R.drawable.ic_doc_word, R.color.format_word, "application/msword", Category.OFFICE, "doc"),
    DOCX("DOCX", R.drawable.ic_doc_word, R.color.format_word,
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document", Category.OFFICE, "docx"),
    XLS("XLS", R.drawable.ic_doc_excel, R.color.format_excel, "application/vnd.ms-excel", Category.OFFICE, "xls"),
    XLSX("XLSX", R.drawable.ic_doc_excel, R.color.format_excel,
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", Category.OFFICE, "xlsx"),
    PPT("PPT", R.drawable.ic_doc_slides, R.color.format_slides, "application/vnd.ms-powerpoint", Category.OFFICE, "ppt"),
    PPTX("PPTX", R.drawable.ic_doc_slides, R.color.format_slides,
        "application/vnd.openxmlformats-officedocument.presentationml.presentation", Category.OFFICE, "pptx"),
    JPG("JPG", R.drawable.ic_image_gallary, R.color.format_image, "image/jpeg", Category.IMAGE, "jpg", "jpeg"),
    PNG("PNG", R.drawable.ic_png, R.color.format_image, "image/png", Category.IMAGE, "png"),
    WEBP("WEBP", R.drawable.ic_image_gallary, R.color.format_image, "image/webp", Category.IMAGE, "webp"),
    UNKNOWN("FILE", R.drawable.ic_doc_unknown, R.color.format_text, "*/*", null);

    /** The formats this app can turn into a PDF. The older binary Office files are not among them. */
    val convertible get() = this == DOCX || this == XLSX || this == PPTX

    companion object {
        /** [location] (a path or address) is asked only when the name does not say. */
        fun of(fileName: String, location: String = ""): FileFormat =
            byName(fileName) ?: byName(location.substringBefore('?')) ?: UNKNOWN

        private fun byName(name: String): FileFormat? {
            val extension = name.substringAfterLast('/').substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { extension in it.extensions }
        }
    }
}
