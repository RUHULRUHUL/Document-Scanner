package com.bugbd.pdfocr.share

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import com.bugbd.pdfocr.pdf.PdfFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Hands a PDF to Android's print screen, laid out again whenever the paper is changed there. */
class PrintPages(
    private val context: Context, private val name: String, private val pdf: File,
    private val pages: Int, private val perSheet: Int
) : PrintDocumentAdapter() {
    private val scope: CoroutineScope = MainScope()
    private var width = 595f
    private var height = 842f

    override fun onLayout(
        old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?
    ) {
        if (cancel?.isCanceled == true) return callback.onLayoutCancelled()
        new.mediaSize?.let {
            width = it.widthMils * 72 / 1000f
            height = it.heightMils * 72 / 1000f
        }
        val info = PrintDocumentInfo.Builder(name)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(Sheets.count(pages, perSheet))
            .build()
        callback.onLayoutFinished(info, old?.mediaSize != new.mediaSize)
    }

    override fun onWrite(
        ranges: Array<out PageRange>?, target: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback
    ) {
        val stopped = { cancel?.isCanceled == true }
        val job: Job = scope.launch {
            val done = runCatching {
                withContext(Dispatchers.IO) {
                    val ready = if (perSheet == 1) pdf else PdfFiles.temp(context).also {
                        Sheets.write(pdf, perSheet, width, height, it, stopped)
                    }
                    if (!stopped()) ParcelFileDescriptor.AutoCloseOutputStream(target).use { out ->
                        ready.inputStream().use { it.copyTo(out) }
                    }
                    if (ready != pdf) ready.delete()
                }
            }
            when {
                stopped() -> callback.onWriteCancelled()
                done.isSuccess -> callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                else -> callback.onWriteFailed(null)
            }
        }
        job.invokeOnCompletion { runCatching { target.close() } }
    }

    override fun onFinish() = scope.cancel()
}
