package com.bugbd.pdfocr.smart

import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.editor.Filter

/** What a smart scan does with the pictures: how many it takes and how each page should look. */
enum class SmartMode(val label: Int, val icon: Int, val filter: Filter, val hint: Int) {
    CAMERA(R.string.mode_camera, R.drawable.baseline_camera_24, Filter.AUTO, R.string.hint_camera),
    ID_CARD(R.string.mode_id_card, R.drawable.ic_id_card_svg, Filter.AUTO, R.string.hint_id_front),
    BOOK(R.string.mode_book, R.drawable.ic_book, Filter.MAGIC, R.string.hint_book),
    TEST_PAPER(R.string.mode_test_paper, R.drawable.ic_test_paper, Filter.NO_INK, R.string.hint_camera),
    WHITEBOARD(R.string.mode_whiteboard, R.drawable.ic_whiteboard, Filter.WHITEBOARD, R.string.hint_camera),
    SLIDE(R.string.mode_slide, R.drawable.ic_doc_slides, Filter.SCREEN, R.string.hint_camera),
    RECEIPT(R.string.mode_receipt, R.drawable.ic_receipt, Filter.CLEAN, R.string.hint_camera),
    BUSINESS_CARD(R.string.mode_business_card, R.drawable.ic_business_card, Filter.AUTO, R.string.hint_camera),
    PHOTO(R.string.mode_photo, R.drawable.ic_photo, Filter.RESTORE, R.string.hint_camera),
    COLLAGE(R.string.mode_collage, R.drawable.ic_collage, Filter.ORIGINAL, R.string.hint_collage),
}

/** Real sizes of common identity documents, so copies print at true size. */
enum class CardSize(val label: Int, val widthMm: Float, val heightMm: Float, val sides: Int) {
    BANK_CARD(R.string.card_bank, 85.6f, 54f, 2),
    LICENSE(R.string.card_license, 85.6f, 54f, 2),
    PASSPORT(R.string.card_passport, 125f, 88f, 1);

    val ratio get() = widthMm / heightMm
}

const val A4_WIDTH_MM = 210f
const val A4_HEIGHT_MM = 297f

/** Space between the front and the back on the A4 page. */
const val CARD_GAP_MM = 15f
