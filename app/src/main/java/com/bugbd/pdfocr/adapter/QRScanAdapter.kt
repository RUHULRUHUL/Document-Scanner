package com.bugbd.pdfocr.adapter

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bugbd.pdfocr.databinding.QrScanItemBinding
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.model.ScanHistory
import com.bugbd.pdfocr.share.CodeSheet
import com.bugbd.pdfocr.share.Codes
import com.bugbd.pdfocr.share.icon
import com.bugbd.pdfocr.share.label
import com.bugbd.pdfocr.ui.FileFormat
import com.google.android.material.color.MaterialColors

/** Codes and saved documents in the order they were made. */
class QRScanAdapter(
    private val open: (ScanHistory) -> Unit,
    private val more: (ScanHistory, View) -> Unit
) : ListAdapter<ScanHistory, QRScanAdapter.ViewHolder>(DiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(QrScanItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))

    inner class ViewHolder(val binding: QrScanItemBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: ScanHistory) {
            val context = binding.root.context
            if (isDocument(item)) {
                val format = FileFormat.of(item.title)
                binding.title.text = item.title
                binding.descriptionTxt.text = item.description
                binding.icon.setImageResource(format.icon)
                binding.icon.imageTintList = ColorStateList.valueOf(context.getColor(format.color))
            } else {
                val code = Codes.parse(Codes.fromHistory(item.description), CodeSheet.isProduct(CodeSheet.formatOf(item.title)))
                binding.title.text = code.summary
                binding.descriptionTxt.setText(code.kind.label)
                binding.icon.setImageResource(code.kind.icon)
                binding.icon.imageTintList = ColorStateList.valueOf(
                    MaterialColors.getColor(binding.icon, com.google.android.material.R.attr.colorOnPrimaryContainer)
                )
            }
            binding.dateTimeTxt.text = Utils.timeAgo(item.time)
            binding.root.setOnClickListener { open(item) }
            binding.more.setOnClickListener { more(item, it) }
        }
    }

    class DiffCallback : DiffUtil.ItemCallback<ScanHistory>() {
        override fun areItemsTheSame(oldItem: ScanHistory, newItem: ScanHistory) = oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: ScanHistory, newItem: ScanHistory) = oldItem == newItem
    }

    companion object {
        /** Documents are listed by their file name, codes by the kind of code. */
        fun isDocument(item: ScanHistory) = FileFormat.of(item.title) != FileFormat.UNKNOWN
    }
}
