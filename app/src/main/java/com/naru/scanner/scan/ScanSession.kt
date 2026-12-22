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
import com.naru.scanner.data.Drafts
import com.naru.scanner.data.FileMeta
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.ocr.Ocr
import com.naru.scanner.ocr.OcrLang
import com.naru.scanner.pdf.IdKind
import com.naru.scanner.pdf.NameSuggest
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
class ScanPage(val id: Long, file: File, quad: Quad, val detected: Boolean, val focal: Float = 0f, val aspect: Float = 0f) {
    /** بيتغيّر لما الصورة تتنقل لفولدر المسودة. */
    var file: File = file
        internal set
    var quad by mutableStateOf(quad)
    var rotation by mutableIntStateOf(0)
    var filter by mutableStateOf(Prefs.defaultFilter)

    /** قوة الفلتر من 0 لـ 1 (بخطوات 5%). */
    private var strengthStep by mutableIntStateOf(Math.round(Prefs.filterStrength * 20))
    var strength: Float
        get() = strengthStep / 20f
        set(v) { strengthStep = Math.round(v.coerceIn(0f, 1f) * 20) }

    /** بيزيد مع أي تغيير في القص/اللف عشان المعاينة تتحدث. */
    var version by mutableIntStateOf(0)

    fun key(f: ScanFilter = filter) = "$id-$version-$rotation-${f.name}" + if (f == ScanFilter.ORIGINAL) "" else "-$strengthStep"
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

    /** البطاقة: وش اتمسح والضهر لسه موجود (المكان الأول فاضي). */
    var frontMissing by mutableStateOf(false)

    /** 1 = الحجم الحقيقي. */
    var idScale by mutableFloatStateOf(1f)

    /** المسودة المفتوحة دلوقتي (null = مسح جديد). */
    var draftId: String? = null
        private set

    private var draftMark = ""

    private fun mark() = pages.joinToString("|") { p -> p.key() + p.quad.points.joinToString(",") { "${it.x};${it.y}" } } + "/$docName/$idScale/$frontMissing/$idKind/$touched/$picked"

    /** فيه شغل لسه ماتحفظش؟ (مسودة اتفتحت زي ما هي = لأ) */
    val unsaved: Boolean get() = pages.isNotEmpty() && (draftId == null || mark() != draftMark)

    /** يحفظ الجلسة كمسودة ويقفلها. الصور بتتنقل من غير نسخ ومن غير ما يتعمل PDF. */
    suspend fun saveDraft(ctx: Context, name: String) {
        val first = pages.first()
        val thumb = runCatching { preview(ctx, first, 420) }.getOrNull()
        val state = Drafts.ScanState(name, idKind, idScale, frontMissing, pages.toList(), touched, picked)
        val id = draftId ?: Drafts.newId()
        withContext(Dispatchers.IO) { Drafts.saveScan(ctx, id, state, thumb) }
        clear(ctx)
    }

    /** يفتح مسودة مسح أو بطاقة ونكمّل من مكان ما وقفنا. */
    fun openDraft(ctx: Context, id: String): Boolean {
        clear(ctx)
        val st = Drafts.loadScan(ctx, id) { nextId++ } ?: return false
        idKind = st.kind
        docName = st.name
        idScale = st.scale
        frontMissing = st.frontMissing
        touched = st.picked
        picked = st.folder
        pages.addAll(st.pages)
        draftId = id
        draftMark = mark()
        return true
    }

    /** الـ PDF اتعمل خلاص: المسودة بتاعته مالهاش لازمة. */
    fun finish(ctx: Context) {
        val d = draftId
        clear(ctx)
        if (d != null) Drafts.delete(ctx, d)
    }

    /** التصنيف اللي المستخدم اختاره بنفسه (touched) أو اقتراح البرنامج. */
    private var picked by mutableStateOf<String?>(null)
    private var touched by mutableStateOf(false)
    var suggested by mutableStateOf<String?>(null)
        private set
    private var guessedFor = ""

    val folder: String? get() = when {
        touched -> picked
        idKind != null -> FileMeta.IDS.takeIf { it in FileMeta.folders() }
        else -> suggested?.takeIf { it in FileMeta.folders() }
    }

    fun pickFolder(f: String?) { picked = f; touched = true }

    /** بيقرا أول صفحة (على الموبايل) ويقترح تصنيف. مابيغيّرش اختيار المستخدم. */
    suspend fun guessFolder(ctx: Context) {
        val p = pages.firstOrNull() ?: return
        if (touched || idKind != null || guessedFor == p.key()) return
        val key = p.key()
        val found = withContext(Dispatchers.Default) {
            runCatching {
                val b = cpu.withLock { ScanProcessor.render(ctx, p, 2000) } ?: return@runCatching null
                val text = Ocr.use(ctx, OcrLang.BOTH) { it.read(b, 595f, 595f * b.height / b.width) }
                b.recycle()
                NameSuggest.category(text)
            }.getOrNull()
        }
        guessedFor = key
        suggested = found
    }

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
        frontMissing = false
        draftId = null
        picked = null
        touched = false
        suggested = null
        guessedFor = ""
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

    suspend fun addFile(ctx: Context, f: File, hint: Quad?, focal: Float = 0f, guide: Quad? = null): ScanPage = withContext(Dispatchers.Default) {
        val q = cpu.withLock {
            val k = idKind
            val bmp = ScanProcessor.decode(ctx, f, if (k != null) 1600 else 1024)
            val d = bmp?.let {
                // البطاقة: الحواف بتتظبط بدقة، وبنجرب كمان مكان إطار الكاميرا
                if (k != null) DocDetector.findCard(it, k.aspect, guide, hint) else DocDetector.detect(it, 1024)
            }
            bmp?.recycle()
            d
        }
        val fr = if (focal > 0f) focal else exifFocal(f)
        val kind = idKind
        val page = ScanPage(nextId++, f, q ?: hint ?: Quad.inset(0.03f), detected = q != null || hint != null, focal = fr, aspect = kind?.aspect ?: 0f)
        if (kind != null) {
            // ألوان البطاقة زي ما هي، ولو اتصورت واقفة بننيّمها
            page.filter = pages.firstOrNull()?.filter ?: ScanFilter.ORIGINAL
            page.strength = pages.firstOrNull()?.strength ?: Filters.NORMAL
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
                page.strength = pages[retake].strength
                pages[retake] = page
                retakeId = null
            } else if (frontMissing && kind != null) {
                pages.add(0, page)
                frontMissing = false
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

    /** معاينة بالفلتر من الصفحة المقصوصة الجاهزة (من غير فك وقص من الأول). */
    private fun fromBase(page: ScanPage, maxSide: Int, filter: ScanFilter): Bitmap? {
        if (filter == ScanFilter.ORIGINAL) return null
        val base = previews.get(page.key(ScanFilter.ORIGINAL) + "@" + maxSide) ?: return null
        val b = base.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        Filters.apply(b, filter, page.strength)
        return b
    }

    /** يمسح وش من البطاقة، والتاني بيفضل في مكانه. */
    fun removeFace(page: ScanPage) {
        val i = pages.indexOf(page)
        if (i < 0) return
        val wasFront = i == 0 && !frontMissing
        pages.removeAt(i)
        frontMissing = wasFront && pages.isNotEmpty()
        if (retakeId == page.id) retakeId = null
    }

    /** تبديل الوش والضهر. */
    fun swapFaces() {
        if (pages.size == 2) pages.add(pages.removeAt(0)) else if (pages.size == 1) frontMissing = !frontMissing
    }

    /** معاينة الصفحة بالفلتر (بتتخزن مؤقتاً). */
    suspend fun preview(ctx: Context, page: ScanPage, maxSide: Int, filter: ScanFilter = page.filter): Bitmap? {
        val key = page.key(filter) + "@" + maxSide
        previews.get(key)?.let { return it }
        return withContext(Dispatchers.Default) {
            cpu.withLock {
                previews.get(key) ?: fromBase(page, maxSide, filter)?.also { previews.put(key, it) } ?: run {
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
                    // بنحتفظ بالصفحة من غير فلتر عشان تغيير الفلتر أو القوة يبقى لحظي
                    if (filter != ScanFilter.ORIGINAL && maxSide <= 2000) {
                        rotated.copy(Bitmap.Config.ARGB_8888, false)?.let { previews.put(page.key(ScanFilter.ORIGINAL) + "@" + maxSide, it) }
                    }
                    Filters.apply(rotated, filter, page.strength)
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
        folder?.let { FileMeta.setFolder(listOf(out.name), it) }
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
        folder?.let { FileMeta.setFolder(listOf(out.name), it) }
        progress(1f)
        work.deleteRecursively()
        PublicFolder.syncAsync(ctx)
        out
    }

    /** نسخ للمشاركة بعد الحفظ في المعرض. */
    private fun shareDir(ctx: Context) = File(Library.workDir(ctx), "share").also { it.deleteRecursively(); it.mkdirs() }

    private suspend fun toGallery(ctx: Context, b: Bitmap, file: File, folder: String) = withContext(Dispatchers.IO) {
        ScanProcessor.saveJpeg(b, file, 95)
        MediaSaver.save(ctx, folder, file.name, "image/jpeg") { o -> file.inputStream().use { it.copyTo(o) } }
    }

    /** ورقة A4 بالبطاقة كصورة واحدة في المعرض (300 DPI). */
    suspend fun saveIdSheet(ctx: Context, folder: String, progress: (Float) -> Unit): List<File> = withContext(Dispatchers.Default) {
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
        val f = File(shareDir(ctx), Library.sanitize(folder) + " A4.jpg")
        toGallery(ctx, out, f, folder)
        out.recycle()
        work.deleteRecursively()
        progress(1f)
        listOf(f)
    }

    /** كل وش صورة لوحده في المعرض. names = اسم كل وش. */
    suspend fun saveIdFaces(ctx: Context, folder: String, names: List<String>, progress: (Float) -> Unit): List<File> = withContext(Dispatchers.Default) {
        val work = File(dir(ctx), "out").also { it.deleteRecursively(); it.mkdirs() }
        val share = shareDir(ctx)
        val out = idFaces(ctx, work, progress).mapIndexedNotNull { i, src ->
            val b = ScanProcessor.decode(ctx, src, 3600) ?: return@mapIndexedNotNull null
            // علامة النسخة المجانية بتتحط في شريط أبيض تحت الكارت، مش على بيانات البطاقة
            val pic = if (!com.naru.scanner.pdf.Branding.enabled) b else {
                val strip = (minOf(b.width, b.height) * 0.11f).toInt()
                val x = Bitmap.createBitmap(b.width, b.height + strip, Bitmap.Config.ARGB_8888)
                x.eraseColor(android.graphics.Color.WHITE)
                android.graphics.Canvas(x).drawBitmap(b, 0f, 0f, null)
                b.recycle()
                com.naru.scanner.pdf.Branding.stamp(x)
            }
            val f = File(share, Library.sanitize(folder + " - " + (names.getOrNull(i) ?: "${i + 1}")) + ".jpg")
            toGallery(ctx, pic, f, folder)
            pic.recycle()
            f
        }
        work.deleteRecursively()
        progress(1f)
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
