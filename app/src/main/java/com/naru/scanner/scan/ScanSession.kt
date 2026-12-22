package com.naru.scanner.scan

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.pdf.IdKind
import com.naru.scanner.pdf.PageFit
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pdf.PdfTools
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
class ScanPage(val id: Long, val file: File, quad: Quad, val detected: Boolean, val focal: Float = 0f, val aspect: Float = 0f) {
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

    /** وضع البطاقة (وش وضهر على ورقة A4). null = مسح عادي. */
    var idKind by mutableStateOf<IdKind?>(null)

    /** 1 = الحجم الحقيقي. */
    var idScale by mutableFloatStateOf(1f)

    /** شاشة المراجعة المناسبة للوضع الحالي. */
    val reviewRoute: String get() = if (idKind != null) "idcard" else "review"

    /** بداية تصوير جديدة: لو الوضع اتغيّر (بطاقة ↔ ورق) بنبدأ من الأول. */
    fun begin(ctx: Context, kind: IdKind?) {
        if (idKind != kind) clear(ctx)
        idKind = kind
    }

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
        idScale = 1f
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
            // بطاقة: لو الشكل اللي لقيناه نسبته بعيدة عن الكارت يبقى مش هو
            val k = idKind
            val ok = if (d == null || k == null) d else {
                val r = ScanProcessor.pageAspect(d, bmp.width, bmp.height, focal).let { if (it < 1f) 1f / it else it }
                if (r / k.aspect in 0.8f..1.25f) d else null
            }
            bmp?.recycle()
            ok
        }
        val fr = if (focal > 0f) focal else exifFocal(f)
        val kind = idKind
        val page = ScanPage(nextId++, f, q ?: hint ?: Quad.inset(0.03f), detected = q != null || hint != null, focal = fr, aspect = kind?.aspect ?: 0f)
        if (kind != null) {
            // ألوان البطاقة زي ما هي، ولو اتصورت واقفة بننيّمها
            page.filter = ScanFilter.ORIGINAL
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
            val turned = runCatching { androidx.exifinterface.media.ExifInterface(f.absolutePath).getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1) in 5..8
            val w = if (turned) o.outHeight else o.outWidth
            val h = if (turned) o.outWidth else o.outHeight
            if (w > 0 && h > 0 && ScanProcessor.pageAspect(page.quad, w, h, fr) < 1f) page.rotation = 90
        }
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
                    var warped = ScanProcessor.warp(src, page.quad, page.focal, aspect = page.aspect)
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

    /** وشوش البطاقة بأعلى جودة (JPEG) جاهزة للتركيب على A4. */
    private suspend fun idFaces(ctx: Context, work: File, progress: (Float) -> Unit): List<File> {
        val list = withContext(Dispatchers.Main) { pages.toList() }
        return cpu.withLock {
            list.mapIndexed { i, p ->
                val b = ScanProcessor.render(ctx, p, 3600) ?: throw IllegalStateException("card ${i + 1}")
                val f = File(work, "id$i.jpg")
                ScanProcessor.saveJpeg(b, f, 95)
                b.recycle()
                progress((i + 1f) / (list.size + 1))
                f
            }
        }
    }

    /** البطاقة (وش وضهر) على ورقة A4 واحدة. */
    suspend fun saveIdPdf(ctx: Context, name: String, progress: (Float) -> Unit): File = withContext(Dispatchers.Default) {
        val work = File(dir(ctx), "out").also { it.deleteRecursively(); it.mkdirs() }
        val faces = idFaces(ctx, work, progress)
        val out = Library.newFile(ctx, name)
        withContext(Dispatchers.IO) { PdfTools.idCard(ctx, faces, out, idKind ?: IdKind.CARD, idScale) }
        progress(1f)
        work.deleteRecursively()
        PublicFolder.syncAsync(ctx)
        out
    }

    /** ورقة A4 بالبطاقة كصورة في المعرض (300 DPI). */
    suspend fun saveIdImage(ctx: Context, folder: String, progress: (Float) -> Unit) = withContext(Dispatchers.Default) {
        val work = File(dir(ctx), "out").also { it.deleteRecursively(); it.mkdirs() }
        val faces = idFaces(ctx, work, progress).mapNotNull { ScanProcessor.decode(ctx, it, 3600) }
        val kind = idKind ?: IdKind.CARD
        val sheet = Bitmap.createBitmap(2480, 3508, Bitmap.Config.ARGB_8888)
        sheet.eraseColor(android.graphics.Color.WHITE)
        val c = android.graphics.Canvas(sheet)
        val k = 2480 / 595.28f
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
        val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeWidth = 1.6f; color = android.graphics.Color.rgb(204, 204, 204)
        }
        PdfTools.cardSlots(kind, idScale, faces.map { it.width >= it.height }).forEachIndexed { i, s ->
            val r = android.graphics.RectF(s[0] * k, s[1] * k, (s[0] + s[2]) * k, (s[1] + s[3]) * k)
            val rad = kind.radiusMm * com.naru.scanner.pdf.MM * idScale * k
            c.save()
            c.clipPath(android.graphics.Path().apply { addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW) })
            c.drawBitmap(faces[i], null, r, paint)
            c.restore()
            c.drawRoundRect(r, rad, rad, line)
            faces[i].recycle()
        }
        val out = com.naru.scanner.pdf.Branding.stamp(sheet)
        withContext(Dispatchers.IO) {
            MediaSaver.save(ctx, folder, "id_" + System.currentTimeMillis() + ".jpg", "image/jpeg") { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        }
        out.recycle()
        work.deleteRecursively()
        progress(1f)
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
