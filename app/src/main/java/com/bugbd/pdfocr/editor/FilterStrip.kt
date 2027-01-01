package com.bugbd.pdfocr.editor

import android.graphics.Bitmap
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.FilterItemBinding
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val SAMPLE_SIDE = 240

/** Every filter shown on a small copy of the page itself, so it can be chosen by looking. */
class FilterStrip(
    private val list: RecyclerView, private val scope: CoroutineScope, private val onPick: (Filter) -> Unit
) : RecyclerView.Adapter<FilterStrip.Holder>() {
    private val samples = arrayOfNulls<Bitmap>(Filter.entries.size)
    private var shown: PageEdit? = null
    private var chosen: Filter? = null
    private var job: Job? = null

    init {
        list.layoutManager = LinearLayoutManager(list.context, RecyclerView.HORIZONTAL, false)
        // Redrawing a thumbnail or the selection must not blink.
        list.itemAnimator = null
        list.adapter = this
    }

    /** Marks [selected] and, when the picture itself changed, draws the samples again. */
    @android.annotation.SuppressLint("NotifyDataSetChanged")
    fun show(original: File, edit: PageEdit, selected: Filter?) {
        val plain = PageEdit(edit.file, crop = edit.crop, rotation = edit.rotation, erase = edit.erase)
        if (selected != chosen) {
            chosen = selected
            notifyDataSetChanged()
            if (selected != null) list.scrollToPosition(selected.ordinal)
        }
        if (plain == shown) return
        shown = plain
        job?.cancel()
        samples.fill(null)
        notifyDataSetChanged()
        job = scope.launch {
            val base = withContext(Dispatchers.Default) {
                runCatching { renderPage(original, plain, SAMPLE_SIDE) }.getOrNull()
            } ?: return@launch
            val width = base.width
            val height = base.height
            val pixels = IntArray(width * height)
            base.getPixels(pixels, 0, width, 0, 0, width, height)
            base.recycle()
            for (filter in Filter.entries) {
                val sample = withContext(Dispatchers.Default) {
                    val copy = pixels.copyOf()
                    Filters.apply(copy, width, height, plain.copy(filter = filter))
                    Bitmap.createBitmap(copy, width, height, Bitmap.Config.ARGB_8888)
                }
                ensureActive()
                samples[filter.ordinal] = sample
                notifyItemChanged(filter.ordinal)
            }
        }
    }

    override fun getItemCount() = samples.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(FilterItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val filter = Filter.entries[position]
        val views = holder.views
        val selected = filter == chosen
        val accent = MaterialColors.getColor(views.root, androidx.appcompat.R.attr.colorPrimary)
        val density = views.root.resources.displayMetrics.density
        views.image.setImageBitmap(samples[position])
        views.name.setText(filter.label)
        views.name.setTextColor(if (selected) accent else views.root.context.getColor(R.color.hintColor))
        views.name.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        views.frame.strokeColor = if (selected) accent else views.root.context.getColor(R.color.outline)
        views.frame.strokeWidth = ((if (selected) 3 else 1) * density).toInt()
        views.root.isSelected = selected
        views.root.setOnClickListener { onPick(filter) }
    }

    class Holder(val views: FilterItemBinding) : RecyclerView.ViewHolder(views.root)
}
