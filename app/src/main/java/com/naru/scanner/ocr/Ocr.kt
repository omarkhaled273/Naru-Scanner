package com.naru.scanner.ocr

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.pdf.PdfText
import com.naru.scanner.pdf.TextPage
import com.naru.scanner.pdf.TextWord
import com.naru.scanner.scan.Filters
import com.naru.scanner.scan.ScanProcessor
import com.naru.scanner.settings.ScanFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

enum class OcrLang(val code: String) { BOTH("ara+eng"), AR("ara"), EN("eng") }

/** قراءة الكلام من الصور على الموبايل نفسه (عربي وإنجليزي) من غير إنترنت. */
object Ocr {
    private val mutex = Mutex()
    private val invisible = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")

    private fun data(ctx: Context): File {
        val root = File(ctx.noBackupFilesDir, "ocr")
        val dir = File(root, "tessdata").also { it.mkdirs() }
        for (l in listOf("ara", "eng")) {
            val f = File(dir, "$l.traineddata")
            if (f.length() > 100_000) continue
            val tmp = File(dir, "$l.tmp")
            ctx.assets.open("tessdata/$l.traineddata").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(f)
        }
        return root
    }

    /** كلمة بالبكسل + درجة الثقة. */
    private class W(val t: String, val x0: Int, val y0: Int, val x1: Int, val y1: Int, val conf: Float)

    class Engine internal constructor(private val api: TessBaseAPI) {
        /** بيقرا صورة صفحة. w,h = مقاس الصفحة بالـ points (الأماكن بترجع بيهم). */
        fun read(src: Bitmap, w: Float, h: Float): TextPage {
            // الضل والإضاءة المش متساوية بيلخبطوا القراءة: بننضّف الصورة الأول
            val b = ScanProcessor.ensureMutable(src.copy(Bitmap.Config.ARGB_8888, true))
            Filters.apply(b, ScanFilter.GRAY)
            val kx = w / b.width
            val ky = h / b.height
            try {
                val lines = pass(b, TessBaseAPI.PageSegMode.PSM_AUTO, 25f)
                runCatching { recover(b, lines) }
                val out = lines.filter { it.isNotEmpty() }.mapNotNull { l ->
                    PdfText.lineOf(l.map { TextWord(it.t, it.x0 * kx, it.y0 * ky, (it.x1 - it.x0) * kx, (it.y1 - it.y0) * ky) })
                }
                return TextPage(out, ocr = true)
            } finally {
                b.recycle()
            }
        }

        private fun pass(b: Bitmap, mode: Int, minConf: Float): MutableList<MutableList<W>> {
            val lines = ArrayList<MutableList<W>>()
            val word = TessBaseAPI.PageIteratorLevel.RIL_WORD
            api.setPageSegMode(mode)
            try {
                api.setImage(b)
                api.getUTF8Text()
                val it = api.resultIterator ?: return lines
                it.begin()
                do {
                    if (lines.isEmpty() || it.isAtBeginningOf(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)) lines.add(ArrayList())
                    val t = it.getUTF8Text(word)?.replace(invisible, "")?.trim().orEmpty()
                    val conf = it.confidence(word)
                    if (t.isEmpty() || conf < minConf) continue
                    // علامة لوحدها بثقة قليلة = وسخ على الورقة
                    if (t.none { c -> c.isLetterOrDigit() } && conf < 60f) continue
                    val r = it.getBoundingBox(word)
                    if (r == null || r.size < 4 || r[2] <= r[0] || r[3] <= r[1]) continue
                    lines.last().add(W(t, r[0], r[1], r[2], r[3], conf))
                } while (it.next(word))
                it.delete()
            } finally {
                api.clear()
            }
            lines.removeAll { l -> l.isEmpty() }
            return lines
        }

        private fun score(l: List<W>): Float = l.sumOf { w -> ((w.conf - 50f) * w.t.count { it.isLetterOrDigit() }).toDouble() }.toFloat()

        /**
         * المحرك ساعات بيسيب العناوين العربي الكبيرة (بيفتكرها رسمة). هنا بندوّر على أي حبر
         * لسه محدش قراه، ونقراه لوحده بمقاس مناسب، ونحطه مكانه لو القراءة أحسن.
         */
        private fun recover(b: Bitmap, lines: MutableList<MutableList<W>>) {
            val s = 8
            val gw = b.width / s
            val gh = b.height / s
            if (gw < 8 || gh < 8) return
            val cells = IntArray(gw * gh)
            val buf = IntArray(b.width * s)
            for (gy in 0 until gh) {
                b.getPixels(buf, 0, b.width, 0, gy * s, b.width, s)
                for (i in 0 until s) for (x in 0 until gw * s) if ((buf[i * b.width + x] shr 8) and 0xFF < 140) cells[gy * gw + x / s]++
            }
            for (l in lines) for (w in l) if (w.conf >= 60f) {
                val p = ((w.y1 - w.y0) / 4) / s + 1
                for (y in (w.y0 / s - p).coerceAtLeast(0)..(w.y1 / s + p).coerceAtMost(gh - 1))
                    for (x in (w.x0 / s - p).coerceAtLeast(0)..(w.x1 / s + p).coerceAtMost(gw - 1)) cells[y * gw + x] = 0
            }
            var y = 0
            var tries = 0
            while (y < gh && tries < 14) {
                fun has(r: Int): Boolean { for (x in 0 until gw) if (cells[r * gw + x] >= 6) return true; return false }
                if (!has(y)) { y++; continue }
                var last = y
                var e = y + 1
                while (e < gh && e - last <= 2) { if (has(e)) last = e; e++ }
                var l = gw
                var r = -1
                var n = 0
                for (yy in y..last) for (x in 0 until gw) if (cells[yy * gw + x] >= 6) { n++; if (x < l) l = x; if (x > r) r = x }
                val bh = (last - y + 1) * s
                val bw = (r - l + 1) * s
                val top = y * s
                y = e
                if (bh < 2 * s || bh > maxOf(b.width, b.height) * 0.09f || bw < bh * 1.2f || n < 10) continue
                tries++
                band(b, lines, l * s - 12, top - 12, l * s + bw + 12, top + bh + 12)
            }
        }

        /** يوزّع كلمات سطر واحد على الحبر الموجود فعلاً (أكبر فراغات بين الكلمات). */
        private fun spread(b: Bitmap, lines: MutableList<MutableList<W>>) {
            val words = lines.flatten()
            val w = b.width
            val h = b.height
            val px = IntArray(w * h)
            b.getPixels(px, 0, w, 0, 0, w, h)
            val col = BooleanArray(w)
            var top = h
            var bottom = -1
            for (y in 0 until h) for (x in 0 until w) if ((px[y * w + x] shr 8) and 0xFF < 140) { col[x] = true; if (y < top) top = y; if (y > bottom) bottom = y }
            val left = col.indexOfFirst { it }
            val right = col.indexOfLast { it }
            if (left < 0 || bottom < 0) return
            // الفراغات (بداية، نهاية) من الأكبر للأصغر
            val gaps = ArrayList<IntArray>()
            var i = left
            while (i <= right) {
                if (col[i]) { i++; continue }
                var j = i
                while (!col[j]) j++
                gaps.add(intArrayOf(i, j))
                i = j
            }
            val cuts = gaps.sortedByDescending { it[1] - it[0] }.take(words.size - 1).sortedBy { it[0] }
            val rtl = words.sumOf { a -> a.t.count { PdfText.isRtl(it) } } * 2 >= words.sumOf { a -> a.t.count { it.isLetter() } }
            val boxes = if (cuts.size == words.size - 1) {
                val s = listOf(left) + cuts.map { it[1] }
                val e = cuts.map { it[0] } + listOf(right + 1)
                s.zip(e)
            } else {
                val total = words.sumOf { it.t.length + 1 }.toFloat()
                var at = left.toFloat()
                (if (rtl) words.reversed() else words).map { a ->
                    val len = (right + 1 - left) * (a.t.length + 1) / total
                    (at.toInt() to (at + len * a.t.length / (a.t.length + 1)).toInt().coerceAtLeast(at.toInt() + 1)).also { at += len }
                }
            }
            val order = if (rtl) boxes.reversed() else boxes
            val fixed = words.mapIndexed { k, a -> W(a.t, order[k].first, top, order[k].second, bottom + 1, a.conf) }.toMutableList()
            lines.clear()
            lines.add(fixed)
        }

        private fun band(b: Bitmap, lines: MutableList<MutableList<W>>, l0: Int, t0: Int, r0: Int, b0: Int) {
            val near = lines.flatten().filter { w -> minOf(w.y1, b0) - maxOf(w.y0, t0) >= 0.5f * minOf(w.y1 - w.y0, b0 - t0) }
            val old = score(near)
            val x0 = minOf(l0, (near.minOfOrNull { it.x0 } ?: l0) - 8).coerceAtLeast(0)
            val y0 = minOf(t0, (near.minOfOrNull { it.y0 } ?: t0) - 8).coerceAtLeast(0)
            val x1 = maxOf(r0, (near.maxOfOrNull { it.x1 } ?: r0) + 8).coerceAtMost(b.width)
            val y1 = maxOf(b0, (near.maxOfOrNull { it.y1 } ?: b0) + 8).coerceAtMost(b.height)
            // السطر اتقرا كويس والباقي حاجة بسيطة: مش محتاج إعادة
            if (old > 0f && r0 - l0 < 0.25f * (x1 - x0)) return
            var best: List<MutableList<W>> = emptyList()
            var bestScore = 0f
            // سطر واحد خام الأول (أثبت طريقة للعناوين العربي)، وبعدين كفقرة بمقاسين
            for ((target, mode) in listOf(48 to TessBaseAPI.PageSegMode.PSM_RAW_LINE, 56 to TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK, 90 to TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)) {
                val k = minOf(target.toFloat() / (y1 - y0), 4000f / (x1 - x0))
                val pad = 24
                val cw = ((x1 - x0) * k).toInt().coerceAtLeast(8)
                val ch = ((y1 - y0) * k).toInt().coerceAtLeast(8)
                val crop = Bitmap.createBitmap(cw + 2 * pad, ch + 2 * pad, Bitmap.Config.ARGB_8888)
                crop.eraseColor(android.graphics.Color.WHITE)
                // التصغير على خطوتين عشان الحروف ماتتقطعش
                val piece = Bitmap.createBitmap(b, x0, y0, x1 - x0, y1 - y0)
                var small = piece
                while (small.height > ch * 2 && small.width > 16) small = Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
                android.graphics.Canvas(crop).drawBitmap(
                    small, null, android.graphics.Rect(pad, pad, pad + cw, pad + ch), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG),
                )
                val raw = mode == TessBaseAPI.PageSegMode.PSM_RAW_LINE
                val got = pass(crop, mode, if (raw) 42f else 55f)
                // السطر الخام أماكن كلماته مش دقيقة: بنظبطها على الفراغات الحقيقية، وبنفضّل قراءة الفقرة لو قريبة منه
                if (raw && got.isNotEmpty()) spread(crop, got)
                crop.recycle()
                val sc = score(got.flatten()) * if (raw) 0.9f else 1f
                if (sc > bestScore) {
                    bestScore = sc
                    best = got.map { gl ->
                        gl.map { w -> W(w.t, x0 + ((w.x0 - pad) / k).toInt(), y0 + ((w.y0 - pad) / k).toInt(), x0 + ((w.x1 - pad) / k).toInt(), y0 + ((w.y1 - pad) / k).toInt(), w.conf) }.toMutableList()
                    }
                }
            }
            if (best.isEmpty() || bestScore <= maxOf(60f, old * 1.35f)) return
            val drop = near.toSet()
            lines.forEach { l -> l.removeAll { it in drop } }
            val at = lines.indexOfFirst { l -> l.isNotEmpty() && l.minOf { it.y0 } > y0 }
            lines.addAll(if (at < 0) lines.size else at, best)
        }
    }

    /** بيفتح المحرك، يشغّل الشغل، ويقفله (محرك واحد بس في نفس الوقت عشان الذاكرة). */
    suspend fun <T> use(ctx: Context, lang: OcrLang, block: suspend (Engine) -> T): T = mutex.withLock {
        withContext(Dispatchers.Default) {
            val api = TessBaseAPI()
            try {
                val root = withContext(Dispatchers.IO) { data(ctx) }
                check(api.init(root.absolutePath, lang.code)) { "ocr init" }
                block(Engine(api))
            } finally {
                api.recycle()
            }
        }
    }

    /**
     * كلام الملف كله: من طبقة النص لو موجودة، ومن الصورة للصفحات الممسوحة.
     * forceOcr = اقرا من الصورة حتى لو فيه نص (مفيد لو النص المتخزن بايظ).
     */
    suspend fun readFile(
        ctx: Context, file: File, lang: OcrLang, forceOcr: Boolean, allowOcr: Boolean = true,
        maxPages: Int = Int.MAX_VALUE, onPage: suspend (Int, Int, TextPage) -> Unit,
    ) {
        val layer = withContext(Dispatchers.IO) {
            PdfOps.open(file, null).use { doc ->
                (0 until minOf(doc.numberOfPages, maxPages)).map { i ->
                    if (forceOcr) null else runCatching { PdfText.page(doc, i) }.getOrNull()?.takeIf { it.letters >= 12 }
                }
            }
        }
        val n = layer.size
        val need = layer.any { it == null }
        if (!need || !allowOcr) {
            layer.forEachIndexed { i, p -> onPage(i, n, p ?: TextPage(emptyList())) }
            return
        }
        val session = PdfSession.open(file)
        try {
            val sizes = session.allSizes()
            use(ctx, lang) { engine ->
                for (i in 0 until n) {
                    currentCoroutineContext().ensureActive()
                    val have = layer[i]
                    val page = have ?: session.renderDpi(i, 300, 12_000_000L)?.let { b ->
                        engine.read(b, sizes[i][0].toFloat(), sizes[i][1].toFloat()).also { b.recycle() }
                    } ?: TextPage(emptyList(), ocr = true)
                    onPage(i, n, page)
                }
            }
        } finally {
            session.closeNow()
        }
    }
}
