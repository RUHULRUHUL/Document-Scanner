package com.bugbd.pdfocr

import androidx.core.content.ContextCompat
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.library.LibraryStore
import com.bugbd.pdfocr.helper.Utils.Companion.channelID
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.google.android.gms.ads.MobileAds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        MobileAds.initialize(this) {}
        createNotificationChannel(applicationContext)
        CoroutineScope(Dispatchers.IO).launch {
            // Idempotent: only entries still pointing at temporary storage are moved.
            runCatching {
                val dao = ScannerDB.getInstance(applicationContext).scannerDao()
                dao.allScanFiles().forEach { document ->
                    DocumentStore.rescue(applicationContext, document)?.let { dao.updateScanFile(it) }
                }
                com.bugbd.pdfocr.pdf.PdfFiles.clear(applicationContext)
                LibraryStore(applicationContext).purge()
            }
        }
    }

    /** The one kind of notification there is. Its on/off switch is Android's own, opened from Settings. */
    private fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val localized = ContextCompat.getContextForLanguage(context)
            val name: CharSequence = localized.getString(R.string.notify_news)
            val description = localized.getString(R.string.notify_news_about)
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(channelID, name, importance)
            channel.description = description
            val notificationManager = context.getSystemService(
                NotificationManager::class.java
            )
            notificationManager.createNotificationChannel(channel)
        }
    }
}