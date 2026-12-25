package com.bugbd.pdfocr.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.LanguageRowBinding
import com.bugbd.pdfocr.ocr.OcrLanguage
import com.google.android.material.color.MaterialColors

/** Multi-select list; at least one language always stays selected. [selected] is updated in place. */
class LanguageAdapter(private val selected: MutableSet<OcrLanguage>) :
    RecyclerView.Adapter<LanguageAdapter.ViewHolder>() {

    private val list = OcrLanguage.entries

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LanguageRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = list.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = list[position]
        val isSelected = item in selected
        val card = holder.binding.root
        val color = if (isSelected) MaterialColors.getColor(card, androidx.appcompat.R.attr.colorPrimary)
            else card.context.getColor(R.color.textColor)

        holder.binding.txt.text = item.label
        holder.binding.txt.setTextColor(color)
        holder.binding.icon.setColorFilter(color)
        card.isCheckable = true
        card.checkedIcon = null
        card.isChecked = isSelected
        card.strokeWidth = if (isSelected) 3 else 0
        card.setOnClickListener {
            if (item !in selected) {
                selected.add(item)
            } else if (selected.size > 1) {
                selected.remove(item)
            }
            notifyItemChanged(holder.bindingAdapterPosition)
        }
    }

    class ViewHolder(val binding: LanguageRowBinding) : RecyclerView.ViewHolder(binding.root)
}
