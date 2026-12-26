package com.bugbd.pdfocr.ui

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.view.isVisible
import androidx.lifecycle.Observer
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.helper.Utils

/** A toolbar icon that is there only while the phone is offline. A tap says what it means. */
class OfflineIcon @JvmOverloads constructor(context: Context, attributes: AttributeSet? = null) :
    AppCompatImageButton(context, attributes) {

    private val observer = Observer<Boolean> { isVisible = !it }

    init {
        isVisible = false
        setOnClickListener { Utils.showToast(context, context.getString(R.string.no_internet)) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Online.of(context).observeForever(observer)
    }

    override fun onDetachedFromWindow() {
        Online.of(context).removeObserver(observer)
        super.onDetachedFromWindow()
    }
}
