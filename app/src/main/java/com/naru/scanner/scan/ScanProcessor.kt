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

    /** مقاسات ورق شائعة (عرض/طول): لو النسبة قريبة منها بنثبتها عليها. */
    private val STANDARD = floatArrayOf(0.7071f, 0.7727f, 0.6071f)

    private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0],
    )

    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    /**
     * النسبة الحقيقية للورقة (عرض/طول) من الأركان الأربعة.
     * لما الموبايل بيبقى مايل، أطوال الأضلاع في الصورة مش هي الحقيقية (ده اللي كان بيعمل "مط" عرضي).
     * بنحسبها هندسياً من منظور الكاميرا (Zhang & He) باستخدام البعد البؤري الحقيقي للكاميرا لو معروف.
     * focal = البعد البؤري ÷ قطر الصورة (0 = مش معروف).
     */
    fun pageAspect(q: Quad, w: Int, h: Int, focal: Float): Float {
        val p = q.points.map { floatArrayOf(it.x * w, it.y * h) }
        fun len(a: FloatArray, b: FloatArray) = hypot(a[0] - b[0], a[1] - b[1])
        val naive = max(len(p[0], p[1]), len(p[3], p[2])) / max(len(p[0], p[3]), len(p[1], p[2])).coerceAtLeast(1f)
        val u0 = w / 2.0
        val v0 = h / 2.0
        fun v(pt: FloatArray) = doubleArrayOf(pt[0] - u0, pt[1] - v0, 1.0)
        val m1 = v(p[0]); val m2 = v(p[1]); val m3 = v(p[3]); val m4 = v(p[2])
        val c14 = cross(m1, m4)
        val d2 = dot(cross(m2, m4), m3)
        val d3 = dot(cross(m3, m4), m2)
        if (kotlin.math.abs(d2) < 1e-9 || kotlin.math.abs(d3) < 1e-9) return snap(naive)
        val k2 = dot(c14, m3) / d2
        val k3 = dot(c14, m2) / d3
        val n2 = DoubleArray(3) { k2 * m2[it] - m1[it] }
        val n3 = DoubleArray(3) { k3 * m3[it] - m1[it] }
        val diag = hypot(w.toDouble(), h.toDouble())
        val f2 = if (focal > 0f) (focal * diag) * (focal * diag) else {
            val est = if (kotlin.math.abs(n2[2] * n3[2]) > 1e-12) -(n2[0] * n3[0] + n2[1] * n3[1]) / (n2[2] * n3[2]) else -1.0
            if (est > 0 && sqrt(est) in (0.35 * diag)..(3.0 * diag)) est else (0.62 * diag) * (0.62 * diag)
        }
        val num = (n2[0] * n2[0] + n2[1] * n2[1]) / f2 + n2[2] * n2[2]
        val den = (n3[0] * n3[0] + n3[1] * n3[1]) / f2 + n3[2] * n3[2]
        if (num <= 0 || den <= 0) return snap(naive)
        val r = sqrt(num / den).toFloat()
        // لو الحساب طلع غريب أوي بنرجع للطريقة البسيطة
        if (r.isNaN() || r < naive * 0.55f || r > naive * 1.8f) return snap(naive)
        return snap(r)
    }

    private fun snap(r: Float): Float {
        for (s in STANDARD) {
            if (kotlin.math.abs(r / s - 1f) < 0.035f) return s
            if (kotlin.math.abs(r * s - 1f) < 0.035f) return 1f / s
        }
        return r
    }

    /** يقص الورقة ويفردها (perspective) بنسبتها الحقيقية. */
    fun warp(src: Bitmap, q: Quad, focal: Float = 0f, maxPixels: Long = 40_000_000L, aspect: Float = 0f): Bitmap {
        if (q.maxDelta(Quad.FULL) < 0.002f) return src.copy(Bitmap.Config.ARGB_8888, true)
        val w = src.width.toFloat()
        val h = src.height.toFloat()
        val p = q.points.map { floatArrayOf(it.x * w, it.y * h) }
        fun d(a: FloatArray, b: FloatArray) = hypot(a[0] - b[0], a[1] - b[1])
        val sideW = max(d(p[0], p[1]), d(p[3], p[2]))
        val sideH = max(d(p[0], p[3]), d(p[1], p[2]))
        // aspect = نسبة معروفة (بطاقة/جواز): مش محتاجين نحسبها، بس نعرف واقفة ولا نايمة
        val real = pageAspect(q, src.width, src.height, focal)
        val ratio = if (aspect <= 0f) real else if (real >= 1f) aspect else 1f / aspect
        // بنحافظ على الدقة: أطول بعد بياخد طول أطول ضلع
        var outH = sideH
        var outW = outH * ratio
        if (outW < sideW) { val k = sideW / outW; outW *= k; outH *= k }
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
        val warped = warp(src, page.quad, page.focal, aspect = page.aspect)
        src.recycle()
        val rotated = rotate(warped, page.rotation)
        Filters.apply(rotated, page.filter, page.strength)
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

    /** القوة العادية للفلتر (الشريط من 0 لـ 1): أقل منها أقرب للصورة الأصلية، وأكتر منها أقوى. */
    const val NORMAL = 0.7f

    fun apply(b: Bitmap, f: ScanFilter, strength: Float = NORMAL) {
        val k = (strength / NORMAL).coerceIn(0f, 1f / NORMAL)
        when (f) {
            ScanFilter.ORIGINAL -> Unit
            ScanFilter.ENHANCED -> document(b, gray = false, soft = true, k = k)
            ScanFilter.DOCUMENT -> document(b, gray = false, k = k)
            ScanFilter.GRAY -> document(b, gray = true, k = k)
            ScanFilter.BW -> blackWhite(b, k)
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

    /** خريطة الخلفية (إضاءة الورقة) لكل قناة بدقة صغيرة: max ثم تنعيم. */
    private class Background(val w: Int, val h: Int, val ch: Array<FloatArray>)

    private fun background(b: Bitmap, gray: Boolean, shadowThr: Float = 0.6f): Background {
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
            sat < 40 && lums[i] > paperL * shadowThr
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

    /** محسّن: نفس فكرة المستند (بيشيل ضل الموبايل والإيد) بس بمنحنى هادي يحافظ على شكل الصورة الطبيعي والألوان. */
    private val softLut = IntArray(1201) { i ->
        val n = i / 1000f
        val x = ((n - 0.04f) / 0.92f).coerceIn(0f, 1f)
        clamp255(x.pow(1.2f) * 255f)
    }

    /** مستند: يشيل الضل ويخلي الورقة بيضا والكلام واضح (ألوان أو رمادي). */
    private fun document(b: Bitmap, gray: Boolean, soft: Boolean = false, k: Float = 1f) {
        // k = 1 نتيجة الفلتر زي ما هي. غير كده بنمزج مع البكسل الأصلي (أو بنزوّد الفرق)
        val mix = kotlin.math.abs(k - 1f) > 0.01f
        val bg = background(b, gray, if (soft) 0.52f else 0.6f)
        val lutA = if (soft) softLut else docLut
        val satK = if (soft) 1.12f else 1.2f
        val w = b.width
        val xm = XMap(w, bg.w)
        val nch = bg.ch.size
        val rows = Array(nch) { FloatArray(bg.w) }
        forEachStrip(b) { buf, y0, count ->
            for (ry in 0 until count) {
                for (i in 0 until nch) rowBg(bg, i, y0 + ry, b.height, rows[i])
                val base = ry * w
                for (x in 0 until w) {
                    val c = buf[base + x]
                    val f = xm.fx[x]
                    val a0 = xm.x0[x]
                    val a1 = xm.x1[x]
                    if (gray) {
                        val bgv = rows[0][a0] * (1 - f) + rows[0][a1] * f
                        var v = lutA[((lum(c) / bgv) * 1000f).toInt().coerceIn(0, 1200)]
                        if (mix) { val o = lum(c); v = clamp255(o + (v - o) * k) }
                        buf[base + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                    } else {
                        val br = rows[0][a0] * (1 - f) + rows[0][a1] * f
                        val bgg = rows[1][a0] * (1 - f) + rows[1][a1] * f
                        val bb = rows[2][a0] * (1 - f) + rows[2][a1] * f
                        val r = lutA[((((c shr 16) and 0xFF) / br) * 1000f).toInt().coerceIn(0, 1200)]
                        val g = lutA[((((c shr 8) and 0xFF) / bgg) * 1000f).toInt().coerceIn(0, 1200)]
                        val bl = lutA[(((c and 0xFF) / bb) * 1000f).toInt().coerceIn(0, 1200)]
                        val m = (r + g + bl) / 3f
                        var r1 = clamp255(m + (r - m) * satK)
                        var g1 = clamp255(m + (g - m) * satK)
                        var b1 = clamp255(m + (bl - m) * satK)
                        if (mix) {
                            val r0 = (c shr 16) and 0xFF
                            val g0 = (c shr 8) and 0xFF
                            val b0 = c and 0xFF
                            r1 = clamp255(r0 + (r1 - r0) * k)
                            g1 = clamp255(g0 + (g1 - g0) * k)
                            b1 = clamp255(b0 + (b1 - b0) * k)
                        }
                        buf[base + x] = (0xFF shl 24) or (r1 shl 16) or (g1 shl 8) or b1
                    }
                }
            }
        }
    }

    /** أبيض وأسود نضيف بحواف ناعمة (مش مسنّنة). */
    private fun blackWhite(b: Bitmap, k: Float = 1f) {
        val bg = background(b, gray = true)
        val w = b.width
        val xm = XMap(w, bg.w)
        val row = FloatArray(bg.w)
        // القوة هنا = الحد بين الأبيض والأسود: أعلى يعني الكلام أتقل، وأقل يعني أخف
        val t = (0.72f + (k - 1f) * 0.3f).coerceIn(0.42f, 0.86f)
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
