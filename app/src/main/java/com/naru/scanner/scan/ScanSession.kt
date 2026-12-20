package com.naru.scanner.scan

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.pdf.PageFit
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.settings.Prefs
import com.naru.scanner.settings.ScanFilter
import com.naru.scanner.util.MediaSaver
import com.naru.scanner.util.copyUriToFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** focal = البعد البؤري ÷ قطر الصورة (0 = مش معروف) عشان نحسب نسبة الورقة الحقيقية. */
class ScanPage(val id: Long, val file: File, quad: Quad, val detected: Boolean, val focal: Float = 0f) {
    var quad by mutableStateOf(quad)
    var rotation by mutableIntStateOf(0)
    var filter by mutableStateOf(Prefs.defaultFilter)

    /** بيزيد مع أي تغيير في القص/اللف عشان المعاينة تتحدث. */
    var version by mutableIntStateOf(0)

    fun key(f: ScanFilter = filter) = "$id-$version-$rotation-${f.name}"
}

/** جلسة المسح الحالية (الصفحات اللي اتصورت لحد دلوقتي). */
object ScanSession {
    val pages = mutableStateListOf<ScanPage>()
    private var nextId = 1L

    /** لو المستخدم بيعيد تصوير صفحة معينة. */
    var retakeId: Long? = null

    /** اسم الملف اللي هيتحفظ (المستخدم يقدر يغيّره من المراجعة). */
    var docName by mutableStateOf("")

    private val cpu = Mutex()
    private val previews = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun dir(ctx: Context): File = File(ctx.cacheDir, "scan").also { it.mkdirs() }

    fun byId(id: Long): ScanPage? = pages.firstOrNull { it.id == id }

    fun clear(ctx: Context) {
        pages.clear()
        retakeId = null
        docName = ""
        previews.evictAll()
        dir(ctx).deleteRecursively()
    }

    /** يضيف صورة (من الكاميرا أو المعرض) ويكتشف حواف الورقة فيها. */
    /** البعد البؤري من EXIF (مكافئ 35mm) للصور اللي جاية من المعرض. */
    private fun exifFocal(f: File): Float = runCatching {
        val e = androidx.exifinterface.media.ExifInterface(f.absolutePath)
        val f35 = e.getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
        if (f35 in 10..300) f35 / 43.27f else 0f
    }.getOrDefault(0f)

    suspend fun addFile(ctx: Context, f: File, hint: Quad?, focal: Float = 0f): ScanPage = withContext(Dispatchers.Default) {
        val q = cpu.withLock {
            val bmp = ScanProcessor.decode(ctx, f, 1024)
            val d = bmp?.let { DocDetector.detect(it, 1024) }
            bmp?.recycle()
            d
        }
        val fr = if (focal > 0f) focal else exifFocal(f)
        val page = ScanPage(nextId++, f, q ?: hint ?: Quad.inset(0.03f), detected = q != null || hint != null, focal = fr)
        withContext(Dispatchers.Main) {
            val retake = retakeId?.let { id -> pages.indexOfFirst { it.id == id } } ?: -1
            if (retake >= 0) {
                page.filter = pages[retake].filter
                pages[retake] = page
                retakeId = null
            } else {
                pages.add(page)
            }
        }
        page
    }

    suspend fun addUri(ctx: Context, uri: Uri): ScanPage? = withContext(Dispatchers.IO) {
        val f = File(dir(ctx), "imp_" + System.nanoTime() + ".jpg")
        runCatching { ctx.copyUriToFile(uri, f) }.getOrNull() ?: return@withContext null
        addFile(ctx, f, null)
    }

    /** معاينة الصفحة بالفلتر (بتتخزن مؤقتاً). */
    suspend fun preview(ctx: Context, page: ScanPage, maxSide: Int, filter: ScanFilter = page.filter): Bitmap? {
        val key = page.key(filter) + "@" + maxSide
        previews.get(key)?.let { return it }
        return withContext(Dispatchers.Default) {
            cpu.withLock {
                previews.get(key) ?: run {
                    // الورقة بتبقى جزء من الصورة، فبنفك أكبر شوية عشان الصفحة نفسها تطلع بالدقة المطلوبة
                    val src = ScanProcessor.decode(ctx, page.file, (maxSide * 1.35f).toInt().coerceAtMost(4200)) ?: return@run null
                    var warped = ScanProcessor.warp(src, page.quad, page.focal)
                    src.recycle()
                    val big = maxOf(warped.width, warped.height)
                    if (big > maxSide) {
                        val f = maxSide.toFloat() / big
                        val sc = Bitmap.createScaledBitmap(warped, (warped.width * f).toInt().coerceAtLeast(1), (warped.height * f).toInt().coerceAtLeast(1), true)
                        if (sc !== warped) warped.recycle()
                        warped = sc
                    }
                    val rotated = ScanProcessor.rotate(warped, page.rotation)
                    Filters.apply(rotated, filter)
                    previews.put(key, rotated)
                    rotated
                }
            }
        }
    }

    /** بيجهّز كل الصفحات بأعلى جودة ويعمل منها PDF في المكتبة. */
    suspend fun savePdf(ctx: Context, name: String, progress: (Float) -> Unit): File = withContext(Dispatchers.Default) {
        val list = withContext(Dispatchers.Main) { pages.toList() }
        val work = File(dir(ctx), "out").also { it.deleteRecursively(); it.mkdirs() }
        val maxSide = ScanProcessor.fullMaxSide(ctx)
        val jpgs = ArrayList<File>()
        cpu.withLock {
            list.forEachIndexed { i, p ->
                val b = ScanProcessor.render(ctx, p, maxSide) ?: throw IllegalStateException("page ${i + 1}")
                val f = File(work, String.format(Locale.US, "p%03d.jpg", i + 1))
                ScanProcessor.saveJpeg(b, f, 95)
                b.recycle()
                jpgs.add(f)
                progress((i + 1f) / (list.size + 1))
            }
        }
        val out = Library.newFile(ctx, name)
        withContext(Dispatchers.IO) {
            PdfOps.imagesToPdf(ctx, jpgs.map { Uri.fromFile(it) }, out, PageFit.IMAGE) { _, _ -> }
        }
        progress(1f)
        work.deleteRecursively()
        PublicFolder.syncAsync(ctx)
        out
    }

    /** بيحفظ الصفحات كصور JPEG في المعرض. */
    suspend fun saveImages(ctx: Context, folder: String, progress: (Float) -> Unit): Int = withContext(Dispatchers.Default) {
        val list = withContext(Dispatchers.Main) { pages.toList() }
        val maxSide = ScanProcessor.fullMaxSide(ctx)
        var n = 0
        cpu.withLock {
            list.forEachIndexed { i, p ->
                val b = ScanProcessor.render(ctx, p, maxSide)?.let { com.naru.scanner.pdf.Branding.stamp(it) } ?: return@forEachIndexed
                withContext(Dispatchers.IO) {
                    MediaSaver.save(ctx, folder, String.format(Locale.US, "scan_%03d.jpg", i + 1), "image/jpeg") {
                        b.compress(Bitmap.CompressFormat.JPEG, 95, it)
                    }
                }
                b.recycle()
                n++
                progress((i + 1f) / list.size)
            }
        }
        n
    }
}
