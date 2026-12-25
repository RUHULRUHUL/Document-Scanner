package com.bugbd.pdfocr.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.io.Serializable

data class OnboardingItem(val icon: Int, val title: Int, val body: Int)

data class PdfOption(val title: Int, val iconRes: Int)

@Entity
data class ScanHistory(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val title: String,
    val description: String,
    val time:Long
): Serializable
