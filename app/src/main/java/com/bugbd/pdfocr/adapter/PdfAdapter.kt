package com.bugbd.pdfocr.adapter

import android.annotation.SuppressLint
import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.DocumentItemBinding
import com.bugbd.pdfocr.helper.PdfBitmapCache
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.helper.Utils.Companion.formatFileSize
import com.bugbd.pdfocr.helper.Utils.Companion.getPdfFileSizeFromUri
import com.bugbd.pdfocr.helper.Utils.Companion.renderFirstPageFromPdfUri
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.ui.Category
import com.bugbd.pdfocr.ui.FileFormat
import com.bugbd.pdfocr.ui.showFormat
import com.bugbd.pdfocr.ui.showFormatIcon
import com.bugbd.pdfocr.ui.showPreview
import kotlinx.coroutines.MainScope

class PdfAdapter(
    val context: Context,
    private val shareEvent:(model: ScanFile) -> Unit
) : RecyclerView.Adapter<PdfAdapter.ViewHolder>() {
    private val list: MutableList<ScanFile> = mutableListOf()
    fun updateItems(filteredList: List<ScanFile>) {
        val diffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = list.size
            override fun getNewListSize() = filteredList.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                list[oldItemPosition].id == filteredList[newItemPosition].id

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                list[oldItemPosition] == filteredList[newItemPosition]
        })
        list.clear()
        list.addAll(filteredList)
        diffResult.dispatchUpdatesTo(this)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(
            DocumentItemBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
        )
    }

    override fun getItemCount(): Int {

        return list.size
    }

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        try {
            val item = list.getOrNull(position) ?: return
            
            if (item.fileName.isNotEmpty()) {
                val fileUri = try {
                    item.fileUrl.toUri()
                } catch (e: Exception) {
                    null
                }

                val sizeBytes = fileUri?.let { getPdfFileSizeFromUri(context, it) } ?: 0L
                val readableSize = if (sizeBytes > 0) " · ${formatFileSize(sizeBytes)}" else ""

                val format = FileFormat.of(item.fileName, item.fileUrl)
                val views = holder.binding
                views.title.text = item.fileName
                views.timeAgoTxt.text = "${Utils.timeAgo(item.time)}$readableSize"
                views.tag.showFormat(format)
                showPages(views, 0)
                views.icon.showFormatIcon(format)
                views.icon.tag = item.fileUrl

                if (format.category == Category.IMAGE) {
                    views.icon.showPreview()
                    views.icon.load(item.fileUrl) {
                        error(format.icon)
                        crossfade(true)
                    }
                } else if (format == FileFormat.PDF && fileUri != null) {
                    val cached = PdfBitmapCache.get(item.fileUrl)
                    if (cached != null) {
                        views.icon.showPreview()
                        views.icon.setImageBitmap(cached)
                    }
                    renderFirstPageFromPdfUri(context, fileUri) { bitmap, totalPages ->
                        // The row may be showing another document by now.
                        if (views.icon.tag != item.fileUrl) return@renderFirstPageFromPdfUri
                        if (bitmap != null && cached == null) {
                            views.icon.showPreview()
                            views.icon.setImageBitmap(bitmap)
                            PdfBitmapCache.put(item.fileUrl, bitmap)
                        }
                        showPages(views, totalPages)
                    }
                }

                holder.binding.mainLayout.setOnClickListener {
                    val currentPosition = holder.bindingAdapterPosition
                    if (currentPosition != RecyclerView.NO_POSITION) {
                        val currentItem = list[currentPosition]
                        shareEvent(currentItem)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }


    private fun showPages(views: DocumentItemBinding, count: Int) {
        views.pageTxt.isVisible = count > 0
        views.dotDivider.isVisible = count > 0
        if (count > 0) views.pageTxt.text = context.getString(R.string.page_count, count)
    }

    class ViewHolder(val binding: DocumentItemBinding) : RecyclerView.ViewHolder(binding.root)
}