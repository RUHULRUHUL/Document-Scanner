package com.bugbd.pdfocr.ui

import com.bugbd.pdfocr.R

/** The groups documents are filtered by. */
enum class Category(val label: Int, val icon: Int) {
    PDF(R.string.category_pdf, R.drawable.ic_pdf_img),
    IMAGE(R.string.category_images, R.drawable.ic_image_gallary),
    TEXT(R.string.category_text, R.drawable.ic_text_file),
    OFFICE(R.string.category_office, R.drawable.ic_doc_word);

    companion object {
        /** Null for a file of no known format: it belongs to no group. */
        fun of(fileName: String, location: String = "") = FileFormat.of(fileName, location).category
    }
}
