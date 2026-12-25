package com.bugbd.pdfocr.adapter

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.helper.PdfBitmapCache
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.model.Folder
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.ui.Category
import com.bugbd.pdfocr.ui.FileFormat
import com.bugbd.pdfocr.ui.showFormat
import com.bugbd.pdfocr.ui.showFormatIcon
import com.bugbd.pdfocr.ui.showIcon
import com.bugbd.pdfocr.ui.showPreview
import com.google.android.material.card.MaterialCardView

sealed interface LibraryItem {
    data class Directory(val folder: Folder, val count: Int, val closed: Boolean) : LibraryItem
    data class Document(val file: ScanFile, val size: Long, val locked: Boolean, val selected: Boolean) : LibraryItem
}

/** Folders and documents, as a list or as a grid. A long press starts selecting. */
class LibraryAdapter(
    private val context: Context,
    private val onClick: (LibraryItem) -> Unit,
    private val onLongClick: (LibraryItem) -> Unit,
    private val onMore: (LibraryItem) -> Unit
) : ListAdapter<LibraryItem, LibraryAdapter.Holder>(Difference) {

    var grid = false
        @android.annotation.SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val card = view as MaterialCardView
        val image: ImageView = view.findViewById(R.id.image)
        val name: TextView = view.findViewById(R.id.name)
        val details: TextView = view.findViewById(R.id.details)
        val star: ImageView = view.findViewById(R.id.star)
        val more: View = view.findViewById(R.id.more)
        val format: TextView = view.findViewById(R.id.format)
    }

    override fun getItemViewType(position: Int) = if (grid) R.layout.library_grid_item else R.layout.library_list_item

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(LayoutInflater.from(parent.context).inflate(viewType, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        holder.card.setOnClickListener { onClick(item) }
        holder.card.setOnLongClickListener { onLongClick(item); true }
        holder.more.setOnClickListener { onMore(item) }
        holder.star.isVisible = false
        holder.card.isChecked = false
        holder.image.tag = null
        holder.format.isVisible = false
        when (item) {
            is LibraryItem.Directory -> {
                holder.name.text = item.folder.name
                holder.details.text = context.getString(R.string.folder_items, item.count)
                holder.image.showIcon(if (item.closed) R.drawable.ic_lock else R.drawable.ic_folder, R.color.hintColor)
            }

            is LibraryItem.Document -> bind(holder, item)
        }
    }

    private fun bind(holder: Holder, item: LibraryItem.Document) {
        val file = item.file
        holder.name.text = file.fileName
        holder.details.text = listOfNotNull(
            Utils.timeAgo(file.time),
            Utils.formatFileSize(item.size).takeIf { item.size > 0 },
            file.tags.takeIf { it.isNotEmpty() }?.let { "# $it" }
        ).joinToString(" · ")
        holder.star.isVisible = file.favorite
        holder.card.isChecked = item.selected
        val format = FileFormat.of(file.fileName, file.fileUrl)
        holder.format.showFormat(format)
        // A locked document shows no preview.
        if (item.locked) {
            holder.image.showIcon(R.drawable.ic_lock, R.color.hintColor)
            return
        }
        holder.image.showFormatIcon(format)
        holder.image.tag = file.fileUrl
        when (format.category) {
            Category.IMAGE -> {
                holder.image.showPreview()
                holder.image.load(file.fileUrl) { error(format.icon) }
            }

            Category.PDF -> {
                val cached = PdfBitmapCache.get(file.fileUrl)
                if (cached != null) {
                    holder.image.showPreview()
                    holder.image.setImageBitmap(cached)
                } else {
                    Utils.renderFirstPageFromPdfUri(context, file.fileUrl.toUri()) { bitmap, _ ->
                        if (bitmap != null) {
                            PdfBitmapCache.put(file.fileUrl, bitmap)
                            // The row may be showing another document by now.
                            if (holder.image.tag == file.fileUrl) {
                                holder.image.showPreview()
                                holder.image.setImageBitmap(bitmap)
                            }
                        }
                    }
                }
            }

            else -> Unit
        }
    }

    private object Difference : DiffUtil.ItemCallback<LibraryItem>() {
        override fun areItemsTheSame(a: LibraryItem, b: LibraryItem) = when {
            a is LibraryItem.Directory && b is LibraryItem.Directory -> a.folder.id == b.folder.id
            a is LibraryItem.Document && b is LibraryItem.Document -> a.file.id == b.file.id
            else -> false
        }

        override fun areContentsTheSame(a: LibraryItem, b: LibraryItem) = a == b
    }
}
