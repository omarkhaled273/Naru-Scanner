package com.naru.scanner.util

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.File

/** طباعة الملف زي ما هو. */
fun printPdf(activity: Context, file: File, name: String, pages: Int) {
    val pm = activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
    pm.print(name, object : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, cb: PrintDocumentAdapter.LayoutResultCallback, extras: Bundle?) {
            if (cancel?.isCanceled == true) { cb.onLayoutCancelled(); return }
            cb.onLayoutFinished(
                PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(if (pages > 0) pages else PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build(),
                old != new,
            )
        }

        override fun onWrite(ranges: Array<out PageRange>?, dest: ParcelFileDescriptor, cancel: CancellationSignal?, cb: PrintDocumentAdapter.WriteResultCallback) {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(dest).use { o -> file.inputStream().use { it.copyTo(o) } }
                cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (t: Throwable) {
                cb.onWriteFailed(t.message)
            }
        }
    }, null)
}
