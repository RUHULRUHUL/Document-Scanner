package com.bugbd.pdfocr.share

import android.content.Context
import android.view.LayoutInflater
import androidx.core.view.isVisible
import com.bugbd.pdfocr.databinding.OptionCardBinding
import com.bugbd.pdfocr.databinding.SheetOptionsBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

class SheetOption(val icon: Int, val label: Int, val hint: Int, val action: () -> Unit)

/** Shows the choices as cards in a popup from the bottom. */
fun showOptions(context: Context, title: String, note: String?, options: List<SheetOption>): BottomSheetDialog {
    val dialog = BottomSheetDialog(context)
    val inflater = LayoutInflater.from(context)
    val views = SheetOptionsBinding.inflate(inflater)
    views.title.text = title
    views.note.text = note
    views.note.isVisible = !note.isNullOrEmpty()
    options.forEach { option ->
        val card = OptionCardBinding.inflate(inflater, views.options, true)
        card.icon.setImageResource(option.icon)
        card.label.setText(option.label)
        card.hint.setText(option.hint)
        card.root.setOnClickListener {
            dialog.dismiss()
            option.action()
        }
    }
    dialog.setContentView(views.root)
    dialog.behavior.skipCollapsed = true
    dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    dialog.show()
    return dialog
}
