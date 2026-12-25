package com.bugbd.pdfocr.ui

import com.bugbd.pdfocr.R

/** The kind of a stored document, decided by its extension. */
enum class Category(val label: Int, val icon: Int) {
    PDF(R.string.category_pdf, R.drawable.ic_pdf_img),
    IMAGE(R.string.category_images, R.drawable.ic_image_gallary),
    TEXT(R.string.category_text, R.drawable.ic_text_file),
    OFFICE(R.string.category_office, R.drawable.ic_file_open_svg);

    companion object {
        fun of(fileName: String) = when (fileName.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg", "png", "webp" -> IMAGE
            "txt" -> TEXT
            "docx", "xlsx", "pptx" -> OFFICE
            else -> PDF
        }
    }
}
