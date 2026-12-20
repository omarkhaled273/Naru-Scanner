package com.naru.scanner.scan

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import com.naru.scanner.pdf.ImageLoader
import com.naru.scanner.settings.ScanFilter
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * معالجة الصفحة: تعديل المنظور (قص الورقة وفردها) + الفلاتر.
 * مفيش أي "شحذ" (sharpening) عشان الحروف تفضل ناعمة وطبيعية.
 */
object ScanProcessor {

    /** أقصى طول ضلع للصورة الكاملة حسب ذاكرة الموبايل. */
    fun fullMaxSide(ctx: Context): Int {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mc = am.largeMemoryClass
        return when {
            mc >= 512 -> 5200
            mc >= 384 -> 4600
            mc >= 256 -> 4000
            else -> 3000
        }
    }

    fun decode(ctx: Context, file: File, maxSide: Int): Bitmap? =
        ImageLoader.decode(ctx, Uri.fromFile(file), maxSide)

    fun ensureMutable(b: Bitmap): Bitmap {
        if (b.isMutable && b.config == Bitmap.Config.ARGB_8888) return b
        val c = b.copy(Bitmap.Config.ARGB_8888, true)
        b.recycle()
        return c
    }

    /** يقص الورقة ويفردها (perspective). */
    fun warp(src: Bitmap, q: Quad, maxPixels: Long = 40_000_000L): Bitmap {
        if (q.maxDelta(Quad.FULL) < 0.002f) return src.copy(Bitmap.Config.ARGB_8888, true)
        val w = src.width.toFloat()
        val h = src.height.toFloat()
        val p = q.points.map { floatArrayOf(it.x * w, it.y * h) }
        fun d(a: FloatArray, b: FloatArray) = hypot(a[0] - b[0], a[1] - b[1])
        var outW = max(d(p[0], p[1]), d(p[3], p[2]))
        var outH = max(d(p[0], p[3]), d(p[1], p[2]))
        if (outW * outH > maxPixels) {
            val f = sqrt(maxPixels / (outW * outH))
            outW *= f
            outH *= f
        }
        val ow = outW.roundToInt().coerceAtLeast(8)
        val oh = outH.roundToInt().coerceAtLeast(8)
        val m = Matrix()
        m.setPolyToPoly(
            floatArrayOf(p[0][0], p[0][1], p[1][0], p[1][1], p[2][0], p[2][1], p[3][0], p[3][1]), 0,
            floatArrayOf(0f, 0f, ow.toFloat(), 0f, ow.toFloat(), oh.toFloat(), 0f, oh.toFloat()), 0, 4,
        )
        val out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        out.eraseColor(android.graphics.Color.WHITE)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG))
        return out
    }

    fun rotate(b: Bitmap, deg: Int): Bitmap {
        val r = ((deg % 360) + 360) % 360
        if (r == 0) return ensureMutable(b)
        val m = Matrix().apply { postRotate(r.toFloat()) }
        val out = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, false)
        if (out !== b) b.recycle()
        return ensureMutable(out)
    }

    /** الصفحة كاملة: فك → قص → لف → فلتر. */
    fun render(ctx: Context, page: ScanPage, maxSide: Int): Bitmap? {
        val src = decode(ctx, page.file, maxSide) ?: return null
        val warped = warp(src, page.quad)
        src.recycle()
        val rotated = rotate(warped, page.rotation)
        Filters.apply(rotated, page.filter)
        return rotated
    }

    fun saveJpeg(b: Bitmap, f: File, quality: Int = 95) {
        f.parentFile?.mkdirs()
        f.outputStream().buffered(1 shl 16).use { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    }
}

/** الفلاتر: كلها بتشتغل على نفس الصورة (in place) شريحة شريحة عشان الذاكرة. */
object Filters {
    private const val STRIP = 128

    fun apply(b: Bitmap, f: ScanFilter) {
        when (f) {
            ScanFilter.ORIGINAL -> Unit
            ScanFilter.ENHANCED -> enhanced(b)
            ScanFilter.DOCUMENT -> document(b, gray = false)
            ScanFilter.GRAY -> document(b, gray = true)
            ScanFilter.BW -> blackWhite(b)
        }
    }

    private fun small(b: Bitmap, side: Int): Pair<IntArray, IntArray> {
        val s = side.toFloat() / max(b.width, b.height)
        val sw = max(1, (b.width * s).roundToInt())
        val sh = max(1, (b.height * s).roundToInt())
        val sm = Bitmap.createScaledBitmap(b, sw, sh, true)
        val px = IntArray(sw * sh)
        sm.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (sm !== b) sm.recycle()
        return px to intArrayOf(sw, sh)
    }

    private fun percentile(hist: IntArray, total: Int, p: Double): Int {
        val target = (total * p).toLong()
        var acc = 0L
        for (i in hist.indices) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return hist.size - 1
    }

    private inline fun forEachStrip(b: Bitmap, block: (px: IntArray, y0: Int, rows: Int) -> Unit) {
        val w = b.width
        val buf = IntArray(w * STRIP)
        var y = 0
        while (y < b.height) {
            val rows = min(STRIP, b.height - y)
            b.getPixels(buf, 0, w, 0, y, w, rows)
            block(buf, y, rows)
            b.setPixels(buf, 0, w, 0, y, w, rows)
            y += rows
        }
    }

    private fun clamp255(v: Float): Int = if (v <= 0f) 0 else if (v >= 255f) 255 else (v + 0.5f).toInt()

    /** محسّن: توازن أبيض (الورقة تبقى بيضا) + تمدد هادي للإضاءة + تشبّع خفيف. */
    private fun enhanced(b: Bitmap) {
        val (px, _) = small(b, 256)
        val hr = IntArray(256); val hg = IntArray(256); val hb = IntArray(256)
        for (c in px) { hr[(c shr 16) and 0xFF]++; hg[(c shr 8) and 0xFF]++; hb[c and 0xFF]++ }
        val n = px.size
        val gr = 242f / max(1, percentile(hr, n, 0.96))
        val gg = 242f / max(1, percentile(hg, n, 0.96))
        val gb = 242f / max(1, percentile(hb, n, 0.96))
        val hl = IntArray(256)
        for (c in px) {
            val l = (((c shr 16) and 0xFF) * gr + ((c shr 8) and 0xFF) * gg + (c and 0xFF) * gb) / 3f
            hl[clamp255(l)]++
        }
        val lo = percentile(hl, n, 0.008).toFloat().coerceAtMost(200f)
        fun lut(gain: Float) = IntArray(256) { v ->
            val x = ((v * gain - lo) / (250f - lo)).coerceIn(0f, 1f)
            clamp255(x.pow(1.1f) * 255f)
        }
        val lr = lut(gr); val lg = lut(gg); val lb = lut(gb)
        forEachStrip(b) { buf, _, rows ->
            val count = rows * b.width
            for (i in 0 until count) {
                val c = buf[i]
                val r = lr[(c shr 16) and 0xFF]
                val g = lg[(c shr 8) and 0xFF]
                val bb = lb[c and 0xFF]
                val m = (r + g + bb) / 3f
                buf[i] = (0xFF shl 24) or (clamp255(m + (r - m) * 1.08f) shl 16) or
                    (clamp255(m + (g - m) * 1.08f) shl 8) or clamp255(m + (bb - m) * 1.08f)
            }
        }
    }

    /** خريطة الخلفية (إضاءة الورقة) لكل قناة بدقة صغيرة: max ثم تنعيم. */
    private class Background(val w: Int, val h: Int, val ch: Array<FloatArray>)

    private fun background(b: Bitmap, gray: Boolean): Background {
        val (px, size) = small(b, 200)
        val sw = size[0]
        val sh = size[1]
        val nch = if (gray) 1 else 3
        // مستوى الورقة العام (أفتح 10% من البكسلات المحايدة)
        val lums = FloatArray(px.size) { lum(px[it]) }
        val sortedL = lums.copyOf().also { it.sort() }
        val paperL = sortedL[(sortedL.size * 0.90).toInt().coerceAtMost(sortedL.size - 1)].coerceAtLeast(1f)
        // البكسل يعتبر "ورقة" لو لونه محايد ومش غامق. الكلام والصور والمساحات الملونة مش ورقة.
        val isPaper = BooleanArray(px.size) { i ->
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val bl = c and 0xFF
            val sat = max(r, max(g, bl)) - min(r, min(g, bl))
            sat < 40 && lums[i] > paperL * 0.68f
        }
        val chans = Array(nch) { k ->
            FloatArray(sw * sh) { i ->
                if (!isPaper[i]) -1f else {
                    val c = px[i]
                    if (gray) lums[i] else when (k) {
                        0 -> ((c shr 16) and 0xFF).toFloat()
                        1 -> ((c shr 8) and 0xFF).toFloat()
                        else -> (c and 0xFF).toFloat()
                    }
                }
            }
        }
        for (k in 0 until nch) {
            var a = maxFilter(chans[k], sw, sh, 2)
            // لون الورقة في القناة دي
            val known = a.filter { it >= 0f }.sorted()
            val paper = if (known.isEmpty()) paperL else known[(known.size * 0.90).toInt().coerceAtMost(known.size - 1)].coerceAtLeast(1f)
            // المساحات اللي مفيهاش ورقة (صور/ألوان) بتاخد لون الورقة العام عشان ماتتغسلش
            for (i in a.indices) if (a[i] < 0f) a[i] = paper
            a = boxFilter(a, sw, sh, 4)
            val floor = paper * 0.55f
            for (i in a.indices) if (a[i] < floor) a[i] = floor
            chans[k] = a
        }
        return Background(sw, sh, chans)
    }

    private fun lum(c: Int): Float =
        ((c shr 16) and 0xFF) * 0.299f + ((c shr 8) and 0xFF) * 0.587f + (c and 0xFF) * 0.114f

    private fun maxFilter(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(a.size)
        val out = FloatArray(a.size)
        for (y in 0 until h) for (x in 0 until w) {
            var m = -1f
            for (i in max(0, x - r)..min(w - 1, x + r)) { val v = a[y * w + i]; if (v > m) m = v }
            tmp[y * w + x] = m
        }
        for (x in 0 until w) for (y in 0 until h) {
            var m = -1f
            for (i in max(0, y - r)..min(h - 1, y + r)) { val v = tmp[i * w + x]; if (v > m) m = v }
            out[y * w + x] = m
        }
        return out
    }

    private fun boxFilter(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(a.size)
        val out = FloatArray(a.size)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f
            var n = 0
            for (i in max(0, x - r)..min(w - 1, x + r)) { s += a[y * w + i]; n++ }
            tmp[y * w + x] = s / n
        }
        for (x in 0 until w) for (y in 0 until h) {
            var s = 0f
            var n = 0
            for (i in max(0, y - r)..min(h - 1, y + r)) { s += tmp[i * w + x]; n++ }
            out[y * w + x] = s / n
        }
        return out
    }

    /** تجهيز معاملات الاستيفاء الأفقي (bilinear) لكل عمود. */
    private class XMap(width: Int, sw: Int) {
        val x0 = IntArray(width)
        val x1 = IntArray(width)
        val fx = FloatArray(width)

        init {
            for (x in 0 until width) {
                val gx = ((x + 0.5f) * sw / width - 0.5f).coerceIn(0f, (sw - 1).toFloat())
                x0[x] = gx.toInt()
                x1[x] = min(sw - 1, x0[x] + 1)
                fx[x] = gx - x0[x]
            }
        }
    }

    private fun rowBg(bg: Background, k: Int, y: Int, height: Int, out: FloatArray) {
        val gy = ((y + 0.5f) * bg.h / height - 0.5f).coerceIn(0f, (bg.h - 1).toFloat())
        val y0 = gy.toInt()
        val y1 = min(bg.h - 1, y0 + 1)
        val fy = gy - y0
        val a = bg.ch[k]
        for (x in 0 until bg.w) out[x] = a[y0 * bg.w + x] * (1 - fy) + a[y1 * bg.w + x] * fy
    }

    /** منحنى "مستند": n = البكسل ÷ الخلفية، وبعدين نقطة سودا + جاما. */
    private val docLut = IntArray(1201) { i ->
        val n = i / 1000f
        val x = ((n - 0.10f) / 0.86f).coerceIn(0f, 1f)
        clamp255(x.pow(1.45f) * 255f)
    }

    /** مستند: يشيل الضل ويخلي الورقة بيضا والكلام واضح (ألوان أو رمادي). */
    private fun document(b: Bitmap, gray: Boolean) {
        val bg = background(b, gray)
        val w = b.width
        val xm = XMap(w, bg.w)
        val nch = bg.ch.size
        val rows = Array(nch) { FloatArray(bg.w) }
        forEachStrip(b) { buf, y0, count ->
            for (ry in 0 until count) {
                for (k in 0 until nch) rowBg(bg, k, y0 + ry, b.height, rows[k])
                val base = ry * w
                for (x in 0 until w) {
                    val c = buf[base + x]
                    val f = xm.fx[x]
                    val a0 = xm.x0[x]
                    val a1 = xm.x1[x]
                    if (gray) {
                        val bgv = rows[0][a0] * (1 - f) + rows[0][a1] * f
                        val v = docLut[((lum(c) / bgv) * 1000f).toInt().coerceIn(0, 1200)]
                        buf[base + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                    } else {
                        val br = rows[0][a0] * (1 - f) + rows[0][a1] * f
                        val bgg = rows[1][a0] * (1 - f) + rows[1][a1] * f
                        val bb = rows[2][a0] * (1 - f) + rows[2][a1] * f
                        val r = docLut[((((c shr 16) and 0xFF) / br) * 1000f).toInt().coerceIn(0, 1200)]
                        val g = docLut[((((c shr 8) and 0xFF) / bgg) * 1000f).toInt().coerceIn(0, 1200)]
                        val bl = docLut[(((c and 0xFF) / bb) * 1000f).toInt().coerceIn(0, 1200)]
                        val m = (r + g + bl) / 3f
                        buf[base + x] = (0xFF shl 24) or (clamp255(m + (r - m) * 1.2f) shl 16) or
                            (clamp255(m + (g - m) * 1.2f) shl 8) or clamp255(m + (bl - m) * 1.2f)
                    }
                }
            }
        }
    }

    /** أبيض وأسود نضيف بحواف ناعمة (مش مسنّنة). */
    private fun blackWhite(b: Bitmap) {
        val bg = background(b, gray = true)
        val w = b.width
        val xm = XMap(w, bg.w)
        val row = FloatArray(bg.w)
        val t = 0.72f
        val e = 0.07f
        forEachStrip(b) { buf, y0, count ->
            for (ry in 0 until count) {
                rowBg(bg, 0, y0 + ry, b.height, row)
                val base = ry * w
                for (x in 0 until w) {
                    val f = xm.fx[x]
                    val bgv = row[xm.x0[x]] * (1 - f) + row[xm.x1[x]] * f
                    val n = lum(buf[base + x]) / bgv
                    val s = ((n - (t - e)) / (2 * e)).coerceIn(0f, 1f)
                    val v = clamp255(s * s * (3 - 2 * s) * 255f)
                    buf[base + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                }
            }
        }
    }
}
