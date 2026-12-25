package com.bugbd.pdfocr.ui

import android.view.LayoutInflater
import android.widget.GridLayout
import com.bugbd.pdfocr.databinding.ScanItemHorizontalBinding

/** Adds one tool card to a grid; cards in a row share its width equally. */
fun GridLayout.addCard(icon: Int, label: CharSequence, onClick: () -> Unit) {
    val card = ScanItemHorizontalBinding.inflate(LayoutInflater.from(context), this, false)
    card.itemIcon.setImageResource(icon)
    card.itemLabel.text = label
    card.root.setOnClickListener { onClick() }
    (card.root.layoutParams as GridLayout.LayoutParams).apply {
        width = 0
        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
    }
    addView(card.root)
}
