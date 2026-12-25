package com.bugbd.pdfocr.bottom_sheet

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.SheetExportBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class FileSaveOptionSelectBottom() : BottomSheetDialogFragment() {

    private var hasSearchablePdf = false
    private var onOptionSelected: ((Int) -> Unit)? = null

    constructor(hasSearchablePdf: Boolean, onOptionSelected: (Int) -> Unit) : this() {
        this.hasSearchablePdf = hasSearchablePdf
        this.onOptionSelected = onOptionSelected
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated by the system, so the callback is gone: close instead of showing dead buttons.
        if (onOptionSelected == null) dismissAllowingStateLoss()
    }

    override fun onStart() {
        super.onStart()
        // Show every option at once, also on short (landscape) screens.
        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val binding = SheetExportBinding.inflate(inflater, container, false)
        binding.searchable.isVisible = hasSearchablePdf
        listOf(binding.searchable to SEARCHABLE_PDF, binding.textPdf to TEXT_PDF, binding.txt to TXT)
            .forEach { (card, option) ->
                card.setOnClickListener {
                    dismiss()
                    onOptionSelected?.invoke(option)
                }
            }
        return binding.root
    }

    companion object {
        val SEARCHABLE_PDF = R.string.export_searchable_pdf
        val TEXT_PDF = R.string.export_text_pdf
        val TXT = R.string.export_txt
    }
}
