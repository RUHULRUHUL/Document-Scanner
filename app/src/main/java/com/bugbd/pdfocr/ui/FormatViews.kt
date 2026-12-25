package com.bugbd.pdfocr.ui

import android.content.res.ColorStateList
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat

private fun colorList(view: android.view.View, id: Int) = ColorStateList.valueOf(view.context.getColor(id))

/** The small "PDF" / "DOCX" tag on a file's picture. */
fun TextView.showFormat(format: FileFormat) {
    isVisible = true
    text = format.label
    backgroundTintList = colorList(this, format.color)
}

/** The format's own icon, in its colour, for a file that has no preview. */
fun ImageView.showFormatIcon(format: FileFormat) = showIcon(format.icon, format.color)

/** An icon standing where a preview picture would be. */
fun ImageView.showIcon(icon: Int, color: Int) {
    scaleType = ImageView.ScaleType.FIT_CENTER
    // Lets the icon keep the same proportion in a list row and in a large grid tile.
    // match_parent has no size yet; such a picture is a 48dp thumbnail.
    val side = listOf(layoutParams.width, layoutParams.height).filter { it > 0 }.minOrNull()
        ?: (48 * resources.displayMetrics.density).toInt()
    val inset = side / 4
    setPadding(inset, inset, inset, inset)
    setImageResource(icon)
    ImageViewCompat.setImageTintList(this, colorList(this, color))
}

/** Clears the icon styling before a preview picture is put in. */
fun ImageView.showPreview() {
    scaleType = ImageView.ScaleType.CENTER_CROP
    setPadding(0, 0, 0, 0)
    ImageViewCompat.setImageTintList(this, null)
}
