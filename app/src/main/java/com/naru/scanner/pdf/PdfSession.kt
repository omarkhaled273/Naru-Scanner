package com.naru.scanner.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** PDFium (اللي جوه PdfRenderer) مش آمن مع أكتر من thread، فكل الرسم بيعدي من قفل واحد. */
object PdfLock {
    val mutex = Mutex()
}

/**
 * جلسة عرض لملف PDF: بتفضل مفتوحة طول ما الشاشة مفتوحة عشان الرسم يبقى سريع.
 * open() بترمي SecurityException لو الملف محمي بكلمة سر.
 */
class PdfSession private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) {
    val pageCount: Int = renderer.pageCount
    private val sizes = arrayOfNulls<IntArray>(pageCount)

    @Volatile
    private var closed = false

    private fun sizeLocked(i: Int): IntArray {
        sizes[i]?.let { return it }
        val p = renderer.openPage(i)
        val s = try {
            intArrayOf(p.width, p.height)
        } finally {
            p.close()
        }
        sizes[i] = s
        return s
    }

    /** مقاسات كل الصفحات بالـ points (عرض، طول) بعد اللف. */
    suspend fun allSizes(): List<IntArray> = PdfLock.mutex.withLock {
        withContext(Dispatchers.IO) {
            if (closed) emptyList() else (0 until pageCount).map { sizeLocked(it) }
        }
    }

    /** يرسم صفحة بعرض معيّن بالبكسل. */
    suspend fun render(index: Int, widthPx: Int): Bitmap? = PdfLock.mutex.withLock {
        withContext(Dispatchers.IO) {
            if (closed || index !in 0 until pageCount) return@withContext null
            val page = renderer.openPage(index)
            try {
                val w = widthPx.coerceIn(16, 4096)
                val h = (w.toLong() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 8192)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            } catch (oom: OutOfMemoryError) {
                null
            } finally {
                page.close()
            }
        }
    }

    /** يرسم صفحة بدقة DPI (للتصدير كصور). بيصغّر تلقائي لو الصورة هتعدي maxPixels. */
    suspend fun renderDpi(index: Int, dpi: Int, maxPixels: Long = 40_000_000L): Bitmap? = PdfLock.mutex.withLock {
        withContext(Dispatchers.IO) {
            if (closed || index !in 0 until pageCount) return@withContext null
            val page = renderer.openPage(index)
            try {
                var w = page.width * dpi / 72.0
                var h = page.height * dpi / 72.0
                if (w * h > maxPixels) {
                    val f = sqrt(maxPixels / (w * h))
                    w *= f
                    h *= f
                }
                val bmp = Bitmap.createBitmap(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                bmp
            } finally {
                page.close()
            }
        }
    }

    /** يقفل الجلسة في الخلفية (آمن تناديه من onDispose). */
    fun close() {
        CoroutineScope(Dispatchers.IO).launch { closeNow() }
    }

    suspend fun closeNow() {
        PdfLock.mutex.withLock {
            if (!closed) {
                closed = true
                runCatching { renderer.close() }
                runCatching { pfd.close() }
            }
        }
    }

    companion object {
        suspend fun open(file: File): PdfSession = PdfLock.mutex.withLock {
            withContext(Dispatchers.IO) {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    PdfSession(pfd, PdfRenderer(pfd))
                } catch (t: Throwable) {
                    runCatching { pfd.close() }
                    throw t
                }
            }
        }
    }
}

class Thumb(val bitmap: Bitmap?, val pages: Int, val locked: Boolean, val broken: Boolean = false)

/** صور مصغرة لأول صفحة + عدد الصفحات، مع كاش في الذاكرة. */
object Thumbs {
    private val cache = object : LruCache<String, Thumb>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Thumb): Int = (value.bitmap?.byteCount ?: 0) + 256
    }

    fun invalidate() = cache.evictAll()

    /** صورة واحدة لكل ملف (240px) بتتستخدم في كل الأماكن، فمفيش رسم مكرر. */
    suspend fun get(file: File, @Suppress("UNUSED_PARAMETER") widthPx: Int = 240): Thumb {
        val key = "${file.absolutePath}|${file.lastModified()}|${file.length()}"
        cache.get(key)?.let { return it }
        val t = PdfLock.mutex.withLock {
            withContext(Dispatchers.IO) { load(file, 240) }
        }
        cache.put(key, t)
        return t
    }

    private fun load(file: File, widthPx: Int): Thumb {
        val pfd = try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (t: Throwable) {
            return Thumb(null, 0, locked = false, broken = true)
        }
        try {
            val r = try {
                PdfRenderer(pfd)
            } catch (se: SecurityException) {
                return Thumb(null, 0, locked = true)
            } catch (t: Throwable) {
                return Thumb(null, 0, locked = false, broken = true)
            }
            try {
                val n = r.pageCount
                if (n == 0) return Thumb(null, 0, false)
                val page = r.openPage(0)
                try {
                    val w = widthPx.coerceAtLeast(16)
                    val h = (w.toLong() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 4096)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    return Thumb(bmp, n, false)
                } finally {
                    page.close()
                }
            } finally {
                r.close()
            }
        } catch (t: Throwable) {
            return Thumb(null, 0, locked = false, broken = true)
        } finally {
            runCatching { pfd.close() }
        }
    }
}
