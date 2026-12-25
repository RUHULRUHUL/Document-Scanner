package com.bugbd.pdfocr.bottom_sheet

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.adapter.PdfOptionsAdapter
import com.bugbd.pdfocr.databinding.BottomSheetBinding
import com.bugbd.pdfocr.model.PdfOption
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
        val binding = BottomSheetBinding.inflate(inflater, container, false)
        val options = buildList {
            if (hasSearchablePdf) add(PdfOption(SEARCHABLE_PDF, R.drawable.ic_file_open_svg))
            add(PdfOption(TEXT_PDF, R.drawable.ic_file_open_svg))
            add(PdfOption(TXT, R.drawable.ic_text_file))
        }
        binding.recyclerViewOptions.layoutManager = LinearLayoutManager(context)
        binding.recyclerViewOptions.adapter = PdfOptionsAdapter(options) { option ->
            dismiss()
            onOptionSelected?.invoke(option.title)
        }
        return binding.root
    }

    companion object {
        val SEARCHABLE_PDF = R.string.export_searchable_pdf
        val TEXT_PDF = R.string.export_text_pdf
        val TXT = R.string.export_txt
    }
}
