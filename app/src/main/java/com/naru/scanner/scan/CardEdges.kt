package com.naru.scanner.scan

import android.graphics.Bitmap
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * ضبط دقيق لحواف البطاقة بعد التحديد: بنفرد الكارت بمقاسه الحقيقي (بالمللي)، ونتعلم ألوان السطح اللي حواليه
 * (حتى لو مفرش منقوش)، وعلى كل ضلع بندوّر على النقطة اللي بيخلص عندها السطح ويبدأ الكارت، وبعدين نمشي خط على النقط دي.
 */
object CardEdges {
    /** الأبعاد بالمللي: قد إيه بندوّر برّه وجوه الحافة الحالية. */
    private const val OUT = 9f
    private const val IN = 5f
    /** صورة مقصوصة على الكارت: مفيش كتير برّه، والميل ممكن يدخّل الحافة لجوه أكتر. */
    private const val FOUT = 5f
    private const val FIN = 13f
    private const val STEP = 0.12f
    private const val WIN = 2.2f
    private const val N = 72

    private class Img(val px: IntArray, val w: Int, val h: Int)

    /** score من 0 لـ 1: قد إيه الأضلاع الأربعة واقفة على حافة حقيقية بين السطح والكارت. */
    class Result(val quad: Quad, val score: Float)

    /**
     * بيظبط كل الاحتمالات (التحديد، إطار الكاميرا…) وبيرجع أحسن واحد حوافه واضحة.
     * guide = إطار الكاميرا: الكارت لازم يكون قريب منه، فالصورة الشخصية اللي على الكارت ماتتحسبش كارت.
     */
    fun find(bitmap: Bitmap, aspect: Float, seeds: List<Quad>, guide: Quad? = null): Result? {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 200 || h < 200) return null
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val img = Img(px, w, h)

        // صورة جاهزة مقصوصة على الكارت (من المعرض): الكارت مالي الصورة كلها تقريباً
        val tight = guide == null && aspectError(Quad.FULL, w, h, aspect) < 0.15f
        if (tight) {
            val bg = surface(px, w, h, guide, 0.02f)
            var best: Result? = null
            var bestV = 0f
            if (bg.isNotEmpty()) for (f in floatArrayOf(0.01f, 0.05f, 0.09f)) {
                val r = settle(img, bg, Quad.inset(f), aspect, frame = true) ?: continue
                val e = aspectError(r.quad, w, h, aspect)
                val v = r.score * kotlin.math.exp(-(e / 0.08f) * (e / 0.08f)) * area(r.quad)
                if (r.score > 0.12f && e < 0.13f && area(r.quad) > 0.55f && v > bestV) { best = r; bestV = v }
            }
            val other = normal(img, seeds, aspect, null)
            if (other != null && other.score > 0.6f && area(other.quad) > 0.2f && (best == null || other.score > best.score + 0.25f)) return other
            return best?.let { Result(it.quad, 1f) } ?: Result(Quad.inset(0.004f), 1f)
        }
        return normal(img, seeds, aspect, guide)
    }

    private fun normal(img: Img, seeds: List<Quad>, aspect: Float, guide: Quad?): Result? {
        val bg = surface(img.px, img.w, img.h, guide)
        if (bg.isEmpty()) return null
        var best: Result? = null
        val seen = ArrayList<Quad>()
        for (s in seeds) {
            if (seen.any { it.maxDelta(s) < 0.006f }) continue
            seen.add(s)
            val r = settle(img, bg, s, aspect, frame = false) ?: continue
            if (guide != null && !near(r.quad, guide)) continue
            // النسبة لازم تطلع نسبة كارت
            val e = aspectError(r.quad, img.w, img.h, aspect)
            val score = r.score * kotlin.math.exp(-(e / 0.17f) * (e / 0.17f))
            if (best == null || score > best.score) best = Result(r.quad, score)
        }
        return best
    }

    /** كام مرة ورا بعض: كل مرة من مكان أدق. */
    private fun settle(img: Img, bg: List<FloatArray>, seed: Quad, aspect: Float, frame: Boolean): Result? {
        var q = seed
        for (i in 0 until 3) {
            val r = pass(img, bg, q, aspect, last = false, frame = frame) ?: return null
            val moved = r.quad.maxDelta(q)
            q = r.quad
            if (moved < 0.002f) break
        }
        return pass(img, bg, q, aspect, last = true, frame = frame)
    }

    fun area(q: Quad): Float {
        val p = q.points
        var a = 0f
        for (i in 0 until 4) { val u = p[i]; val v = p[(i + 1) % 4]; a += u.x * v.y - v.x * u.y }
        return abs(a) / 2f
    }

    /** الشكل ده في مكان إطار الكاميرا وبحجمه تقريباً؟ (التقاطع ÷ الاتحاد) */
    fun near(q: Quad, guide: Quad): Boolean {
        fun inside(q: Quad, x: Float, y: Float): Boolean {
            val p = q.points
            var pos = 0
            var neg = 0
            for (i in 0 until 4) {
                val a = p[i]; val b = p[(i + 1) % 4]
                val c = (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x)
                if (c > 0) pos++ else if (c < 0) neg++
            }
            return pos == 0 || neg == 0
        }
        var both = 0
        var any = 0
        for (yi in 0 until 48) for (xi in 0 until 48) {
            val x = (xi + 0.5f) / 48; val y = (yi + 0.5f) / 48
            val a = inside(q, x, y); val b = inside(guide, x, y)
            if (a && b) both++
            if (a || b) any++
        }
        return any > 0 && both.toFloat() / any > 0.42f
    }

    /** الفرق عن نسبة الكارت: بالمنظور أو بالطول والعرض العاديين (حساب المنظور من غير بُعد بؤري ممكن يشطح). */
    fun aspectError(q: Quad, w: Int, h: Int, aspect: Float): Float {
        fun len(a: PointF, b: PointF) = kotlin.math.hypot((a.x - b.x) * w, (a.y - b.y) * h)
        val a = (len(q.tl, q.tr) + len(q.bl, q.br)).coerceAtLeast(1f)
        val b = (len(q.tl, q.bl) + len(q.tr, q.br)).coerceAtLeast(1f)
        val plain = abs(kotlin.math.ln(max(a, b) / min(a, b) / aspect))
        val real = abs(kotlin.math.ln(ScanProcessor.pageAspect(q, w, h, 0f).let { if (it < 1f) 1f / it else it } / aspect))
        return min(plain, real)
    }

    /**
     * كارت بإطار أبيض على مفرش فيه أبيض: الإطار شبه السطح، فالخط ممكن يقف على الرسمة اللي جوه.
     * لو فيه برّه الخط ده خط تاني مستقيم والكارت جوّاه أفتح من السطح، يبقى هو الحافة الحقيقية.
     */
    private fun outer(rgb: FloatArray, ok: BooleanArray, nd: Int, line: FloatArray, far: Float): FloatArray? {
        val win = (0.9f / STEP).toInt()
        val cum = Array(N) { i ->
            val c = FloatArray((nd + 1) * 3)
            for (j in 0 until nd) for (k in 0..2) c[(j + 1) * 3 + k] = c[j * 3 + k] + (if (ok[i * nd + j]) rgb[(i * nd + j) * 3 + k] else 0f)
            c
        }
        var best: FloatArray? = null
        var bestV = 0f
        var bestO = 0
        for (o in 0..50) for (tilt in -6..6) {
            // o: المسافة عن الخط الحالي، tilt: ميل بسيط
            val a = line[0] - o * STEP - tilt * 0.35f / 2
            val b = line[1] + tilt * 0.35f
            var n = 0
            var sr = 0f; var sg = 0f; var sb = 0f; var sum = 0f
            for (i in 0 until N) {
                val s = 0.08f + 0.84f * i / (N - 1)
                val j = ((a + b * s + far) / STEP + 0.5f).toInt()
                if (j - win < 0 || j + win > nd || !ok[i * nd + j - win]) continue
                val c = cum[i]
                val r = (c[(j + win) * 3] - 2 * c[j * 3] + c[(j - win) * 3]) / win
                val g = (c[(j + win) * 3 + 1] - 2 * c[j * 3 + 1] + c[(j - win) * 3 + 1]) / win
                val bl = (c[(j + win) * 3 + 2] - 2 * c[j * 3 + 2] + c[(j - win) * 3 + 2]) / win
                sr += r; sg += g; sb += bl
                sum += sqrt(r * r + g * g + bl * bl)
                n++
            }
            if (n < N * 0.7f || sum <= 0f) continue
            val lum = (0.299f * sr + 0.587f * sg + 0.114f * sb) / n
            val same = sqrt(sr * sr + sg * sg + sb * sb) / sum
            if (lum < 16f || same < 0.7f) continue
            if (lum * same > bestV) { bestV = lum * same; best = floatArrayOf(a, b); bestO = o }
        }
        // أقرب من كده يبقى نفس الحافة
        return if (bestO * STEP >= 1.4f) best else null
    }

    /**
     * ألوان السطح اللي تحت الكارت، من حواف الصورة. لو الكارت نفسه واصل للحافة، ألوانه بتظهر هناك كمان:
     * أي لون موجود في نص الصورة (جوه الكارت) بنفس الكثرة مش بيتحسب سطح.
     */
    fun surface(px: IntArray, w: Int, h: Int, guide: Quad? = null, ring: Float = 0.05f, k: Int = 9): List<FloatArray> {
        fun rgb(c: Int) = floatArrayOf(((c shr 16) and 0xFF).toFloat(), ((c shr 8) and 0xFF).toFloat(), (c and 0xFF).toFloat())
        val rw = max(2, (min(w, h) * ring).toInt())
        val step = max(1, (2 * (w + h) * rw) / 3000)
        val v = ArrayList<FloatArray>()
        var n = 0
        for (y in 0 until h) {
            val edge = y < rw || y >= h - rw
            var x = 0
            while (x < w) {
                if (!edge && x == rw) x = w - rw
                if (n++ % step == 0) v.add(rgb(px[y * w + x]))
                x++
            }
        }
        if (v.size < k * 4) return emptyList()
        val c = centers(v, k)
        // نص الكارت
        val cx = guide?.let { g -> g.points.map { it.x }.average().toFloat() } ?: 0.5f
        val cy = guide?.let { g -> g.points.map { it.y }.average().toFloat() } ?: 0.5f
        val hw = guide?.let { g -> (g.tr.x - g.tl.x) * 0.36f } ?: 0.2f
        val hh = guide?.let { g -> (g.bl.y - g.tl.y) * 0.36f } ?: 0.2f
        val x0 = ((cx - hw) * w).toInt().coerceIn(0, w - 1); val x1 = ((cx + hw) * w).toInt().coerceIn(0, w - 1)
        val y0 = ((cy - hh) * h).toInt().coerceIn(0, h - 1); val y1 = ((cy + hh) * h).toInt().coerceIn(0, h - 1)
        val nr = IntArray(k)
        val ni = IntArray(k)
        fun nearest(p: FloatArray): Pair<Int, Float> {
            var bi = 0
            var bd = Float.MAX_VALUE
            for (i in c.indices) {
                val d0 = p[0] - c[i][0]; val d1 = p[1] - c[i][1]; val d2 = p[2] - c[i][2]
                val d = d0 * d0 + d1 * d1 + d2 * d2
                if (d < bd) { bd = d; bi = i }
            }
            return bi to sqrt(bd)
        }
        for (p in v) nr[nearest(p).first]++
        var total = 0
        val sx = max(1, (x1 - x0) / 50)
        val sy = max(1, (y1 - y0) / 50)
        for (y in y0..y1 step sy) for (x in x0..x1 step sx) {
            total++
            val (i, d) = nearest(rgb(px[y * w + x]))
            if (d < 26f) ni[i]++
        }
        return c.filterIndexed { i, _ -> nr[i] >= v.size * 0.004f && ni[i].toFloat() / total < 0.6f * nr[i] / v.size }
    }

    /** frame = الصورة مقصوصة على الكارت: الضلع اللي مش باين حافته يبقى هو حافة الصورة. */
    private fun pass(img: Img, bg: List<FloatArray>, q: Quad, aspect: Float, last: Boolean, frame: Boolean): Result? {
        // الضلع الطويل بالمللي (بطاقة 85.6، جواز 125): بنحسبه من النسبة
        val long = if (aspect > 1.5f) 85.6f else 125f
        val p = listOf(q.tl, q.tr, q.br, q.bl).map { doubleArrayOf(it.x.toDouble() * img.w, it.y.toDouble() * img.h) }
        fun d(a: DoubleArray, b: DoubleArray) = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]))
        val wide = d(p[0], p[1]) + d(p[3], p[2]) >= d(p[0], p[3]) + d(p[1], p[2])
        val mw = if (wide) long else long / aspect
        val mh = if (wide) long / aspect else long
        val m = homography(mw.toDouble(), mh.toDouble(), p) ?: return null

        val far = if (frame) FOUT else OUT
        val nd = ((if (frame) FOUT + FIN else OUT + IN) / STEP).toInt() + 1
        val rgb = Array(4) { FloatArray(N * nd * 3) }
        val ok = Array(4) { BooleanArray(N * nd) }
        val out = DoubleArray(2)
        for (side in 0 until 4) for (i in 0 until N) {
            val s = 0.08f + 0.84f * i / (N - 1)
            for (j in 0 until nd) {
                val t = -far + j * STEP
                val x: Float
                val y: Float
                when (side) {
                    0 -> { x = s * mw; y = t }
                    1 -> { x = mw - t; y = s * mh }
                    2 -> { x = s * mw; y = mh - t }
                    else -> { x = t; y = s * mh }
                }
                map(m, x.toDouble(), y.toDouble(), out)
                if (out[0] < 1 || out[1] < 1 || out[0] > img.w - 3 || out[1] > img.h - 3) continue
                val k = i * nd + j
                ok[side][k] = true
                sample(img, out[0], out[1], rgb[side], k * 3)
            }
        }

        val lines = arrayOfNulls<FloatArray>(4)   // (a, b): t = a + b*s
        val insets = FloatArray(4)
        val outEnd = ((far - 3.2f) / STEP).toInt()
        var score = 0f
        for (side in 0 until 4) {
            val dist = FloatArray(N * nd) { k -> if (ok[side][k]) away(rgb[side][k * 3], rgb[side][k * 3 + 1], rgb[side][k * 3 + 2], bg) else -1f }
            // التذبذب الطبيعي للسطح نفسه
            var ns = 0f
            var nc = 0
            for (i in 0 until N) for (j in 0 until outEnd step 3) { val v = dist[i * nd + j]; if (v >= 0) { ns += v; nc++ } }
            if (nc < 60 && !frame) continue
            val need = if (nc < 60) 14f else max(9f, ns / nc * 1.6f)
            val win = (WIN / STEP).toInt()
            val pts = ArrayList<FloatArray>()
            val cum = FloatArray(nd + 1)
            for (i in 0 until N) {
                var from = nd
                for (j in 0 until nd) if (dist[i * nd + j] >= 0) { from = j; break }
                if (nd - from < win * 3) continue
                cum[from] = 0f
                for (j in from until nd) cum[j + 1] = cum[j] + min(max(dist[i * nd + j], 0f), 60f)
                var best = 0f
                var bj = -1
                for (j in from + win / 2 until nd - win) {
                    val a = max(from, j - win)
                    val v = (cum[j + win] - cum[j]) / win - (cum[j] - cum[a]) / (j - a)
                    if (v > best) { best = v; bj = j }
                }
                if (bj < 0 || best < need) continue
                pts.add(floatArrayOf(0.08f + 0.84f * i / (N - 1), -far + bj * STEP, best))
            }
            if (pts.size < N * 0.4f) continue
            var line = robust(pts) ?: continue
            val o = outer(rgb[side], ok[side], nd, line, far)
            if (o != null) line = o
            lines[side] = line
            if (o != null) {
                score += 0.2f
                insets[side] = 0.5f
                continue
            }
            val inl = pts.filter { abs(it[1] - line[0] - line[1] * it[0]) < 0.6f }
            score += inl.size.toFloat() / N * min(1f, inl.map { it[2] }.average().toFloat() / 26f) / 4f
            // حافة الكارت ممكن تكون مقوّسة شعرة: ندخل لجوه لحد ما الأجزاء دي كمان تطلع برّه
            val dev = pts.map { it[1] - (line[0] + line[1] * it[0]) }.filter { abs(it) < 1.2f }.sorted()
            insets[side] = if (dev.isEmpty()) 0.4f else (dev[(dev.size * 0.93f).toInt().coerceAtMost(dev.size - 1)] + 0.25f).coerceIn(0.3f, 1.1f)
        }
        if (lines.all { it == null }) return null

        // كل ضلع: الخط الجديد، أو القديم (مع نقص بسيط في الآخر) لو مش واضح
        fun off(side: Int, s: Float): Float {
            val l = lines[side]
            val v = if (l != null) l[0] + l[1] * s else 0f
            return if (!last) v else v + (if (l != null) insets[side] else if (frame) 0f else 0.5f)
        }
        fun pts(side: Int): Pair<DoubleArray, DoubleArray> {
            fun at(s: Float): DoubleArray {
                val t = off(side, s)
                return when (side) {
                    0 -> doubleArrayOf((s * mw).toDouble(), t.toDouble())
                    1 -> doubleArrayOf((mw - t).toDouble(), (s * mh).toDouble())
                    2 -> doubleArrayOf((s * mw).toDouble(), (mh - t).toDouble())
                    else -> doubleArrayOf(t.toDouble(), (s * mh).toDouble())
                }
            }
            return at(0f) to at(1f)
        }
        val e = Array(4) { pts(it) }
        val corners = listOf(3 to 0, 0 to 1, 1 to 2, 2 to 3).map { (a, b) -> cross(e[a], e[b]) ?: return null }
        val home = listOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(mw.toDouble(), 0.0), doubleArrayOf(mw.toDouble(), mh.toDouble()), doubleArrayOf(0.0, mh.toDouble()))
        if (corners.indices.any { d(corners[it], home[it]) > (if (frame) 19.0 else 9.0) }) return null
        val r = corners.map { c ->
            map(m, c[0], c[1], out)
            PointF((out[0] / img.w).toFloat().coerceIn(0f, 1f), (out[1] / img.h).toFloat().coerceIn(0f, 1f))
        }
        // ضلع مش باين = مش متأكدين من الشكل كله
        if (!frame) for (l in lines) if (l == null) score *= 0.6f
        return Result(Quad(r[0], r[1], r[2], r[3]), score)
    }

    /** البُعد عن ألوان السطح. ضل الكارت = نفس لون السطح بس أغمق، فبنحسبه سطح (بعقوبة صغيرة). */
    fun away(r: Float, g: Float, b: Float, bg: List<FloatArray>): Float {
        var best = Float.MAX_VALUE
        for (c in bg) {
            val cc = c[0] * c[0] + c[1] * c[1] + c[2] * c[2]
            val s = if (cc < 1f) 1f else ((r * c[0] + g * c[1] + b * c[2]) / cc).coerceIn(0.35f, 1.12f)
            val dr = r - s * c[0]; val dg = g - s * c[1]; val db = b - s * c[2]
            val v = sqrt(dr * dr + dg * dg + db * db) + (if (s < 1f) (1f - s) * sqrt(cc) * 0.3f else 0f)
            if (v < best) best = v
        }
        return best
    }

    /** k-means صغير على ألوان السطح. */
    private fun centers(v: List<FloatArray>, k: Int): List<FloatArray> {
        val c = ArrayList<FloatArray>()
        val sorted = v.sortedBy { it[0] + it[1] + it[2] }
        for (i in 0 until k) c.add(sorted[((i + 0.5f) / k * sorted.size).toInt()].copyOf())
        repeat(8) {
            val sum = Array(k) { FloatArray(4) }
            for (p in v) {
                var bi = 0
                var bd = Float.MAX_VALUE
                for (i in 0 until k) {
                    val d0 = p[0] - c[i][0]; val d1 = p[1] - c[i][1]; val d2 = p[2] - c[i][2]
                    val d = d0 * d0 + d1 * d1 + d2 * d2
                    if (d < bd) { bd = d; bi = i }
                }
                val s = sum[bi]; s[0] += p[0]; s[1] += p[1]; s[2] += p[2]; s[3] += 1f
            }
            for (i in 0 until k) if (sum[i][3] > 0) for (j in 0..2) c[i][j] = sum[i][j] / sum[i][3]
        }
        return c
    }

    /** خط t = a + b*s بأكبر عدد نقط متفقة، وبعدين least squares عليها. */
    private fun robust(p: List<FloatArray>): FloatArray? {
        var best: FloatArray? = null
        var score = 0
        for (i in p.indices step 2) for (j in i + p.size / 4 until p.size step 2) {
            val ds = p[j][0] - p[i][0]
            if (ds < 0.15f) continue
            val b = (p[j][1] - p[i][1]) / ds
            if (abs(b) > 14f) continue
            val a = p[i][1] - b * p[i][0]
            val n = p.count { abs(it[1] - a - b * it[0]) < 0.4f }
            if (n > score) { score = n; best = floatArrayOf(a, b) }
        }
        var l = best ?: return null
        if (score < p.size * 0.45f || score < N * 0.3f) return null
        repeat(2) {
            val inl = p.filter { abs(it[1] - l[0] - l[1] * it[0]) < 0.55f }
            val ms = inl.map { it[0] }.average().toFloat()
            val mt = inl.map { it[1] }.average().toFloat()
            var sxx = 0f
            var sxy = 0f
            for (q in inl) { sxx += (q[0] - ms) * (q[0] - ms); sxy += (q[0] - ms) * (q[1] - mt) }
            if (sxx > 1e-4f) { val b = sxy / sxx; l = floatArrayOf(mt - b * ms, b) }
        }
        return l
    }

    private fun cross(a: Pair<DoubleArray, DoubleArray>, b: Pair<DoubleArray, DoubleArray>): DoubleArray? {
        val (p, p2) = a
        val (q, q2) = b
        val rx = p2[0] - p[0]; val ry = p2[1] - p[1]
        val sx = q2[0] - q[0]; val sy = q2[1] - q[1]
        val den = rx * sy - ry * sx
        if (abs(den) < 1e-9) return null
        val t = ((q[0] - p[0]) * sy - (q[1] - p[1]) * sx) / den
        return doubleArrayOf(p[0] + t * rx, p[1] + t * ry)
    }

    /** متوسط 3×3 حوالين النقطة (ضد التشويش). */
    private fun sample(img: Img, x: Double, y: Double, o: FloatArray, at: Int) {
        val xi = (x + 0.5).toInt().coerceIn(1, img.w - 2)
        val yi = (y + 0.5).toInt().coerceIn(1, img.h - 2)
        var r = 0
        var g = 0
        var b = 0
        for (dy in -1..1) for (dx in -1..1) {
            val c = img.px[(yi + dy) * img.w + xi + dx]
            r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
        }
        o[at] = r / 9f; o[at + 1] = g / 9f; o[at + 2] = b / 9f
    }

    private fun map(m: DoubleArray, x: Double, y: Double, o: DoubleArray) {
        val d = m[6] * x + m[7] * y + 1.0
        o[0] = (m[0] * x + m[1] * y + m[2]) / d
        o[1] = (m[3] * x + m[4] * y + m[5]) / d
    }

    /** من مستطيل (0,0)-(w,h) للأركان الأربعة (tl,tr,br,bl). */
    private fun homography(w: Double, h: Double, p: List<DoubleArray>): DoubleArray? {
        val src = arrayOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(w, 0.0), doubleArrayOf(w, h), doubleArrayOf(0.0, h))
        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val (x, y) = src[i]
            val (u, v) = p[i]
            a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
            a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
        }
        for (c in 0 until 8) {
            var piv = c
            for (r in c + 1 until 8) if (abs(a[r][c]) > abs(a[piv][c])) piv = r
            if (abs(a[piv][c]) < 1e-9) return null
            val t = a[c]; a[c] = a[piv]; a[piv] = t
            for (r in 0 until 8) if (r != c) {
                val f = a[r][c] / a[c][c]
                if (f != 0.0) for (k in c until 9) a[r][k] -= f * a[c][k]
            }
        }
        return DoubleArray(8) { a[it][8] / a[it][it] }
    }
}
