package com.naru.scanner.scan

import android.graphics.Bitmap
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** أربع نقط الورقة بإحداثيات نسبية (0..1): فوق-شمال، فوق-يمين، تحت-يمين، تحت-شمال. */
data class Quad(val tl: PointF, val tr: PointF, val br: PointF, val bl: PointF) {
    val points: List<PointF> get() = listOf(tl, tr, br, bl)

    fun maxDelta(o: Quad): Float =
        points.zip(o.points).maxOf { (a, b) -> max(abs(a.x - b.x), abs(a.y - b.y)) }

    /** يقرّب الأركان من المركز بنسبة صغيرة. */
    fun shrink(f: Float): Quad {
        val cx = points.sumOf { it.x.toDouble() }.toFloat() / 4f
        val cy = points.sumOf { it.y.toDouble() }.toFloat() / 4f
        fun m(p: PointF) = PointF(cx + (p.x - cx) * (1f - f), cy + (p.y - cy) * (1f - f))
        return Quad(m(tl), m(tr), m(br), m(bl))
    }

    fun copyPoints(): Quad = Quad(PointF(tl.x, tl.y), PointF(tr.x, tr.y), PointF(br.x, br.y), PointF(bl.x, bl.y))

    companion object {
        val FULL = Quad(PointF(0f, 0f), PointF(1f, 0f), PointF(1f, 1f), PointF(0f, 1f))
        fun inset(f: Float) = Quad(PointF(f, f), PointF(1 - f, f), PointF(1 - f, 1 - f), PointF(f, 1 - f))

        /** يرتّب أي 4 نقط: أول نقطة أقرب واحدة لفوق-شمال، وبعدين مع عقارب الساعة. */
        fun ordered(pts: List<PointF>): Quad {
            val cx = pts.sumOf { it.x.toDouble() } / 4
            val cy = pts.sumOf { it.y.toDouble() } / 4
            val sorted = pts.sortedBy { atan2(it.y - cy, it.x - cx) }
            val start = sorted.indices.minBy { sorted[it].x + sorted[it].y }
            val r = List(4) { sorted[(start + it) % 4] }
            return Quad(r[0], r[1], r[2], r[3])
        }
    }
}

/**
 * اكتشاف حواف الورقة:
 * 1) "البياض المحايد" لكل بكسل (فاتح ومن غير لون) → Otsu → أكبر مكوّن متصل.
 * 2) خطوط Hough على حدود المكوّن + حدود الصورة نفسها (لو الورقة طالعة برّه الكادر).
 * 3) بنجرب كل رباعي من 4 خطوط ونختار اللي بيغطي الورقة من غير ما ياخد خلفية،
 *    وبعدين بنظبط كل ضلع على الحافة الحقيقية في الصورة (فرق الإضاءة بين الورقة واللي حواليها).
 * كده الورق التاني اللي لازق في الصفحة أو الأرضية الفاتحة مابيبوظوش القص.
 */
object DocDetector {

    private class Line(val th: Double, val rho: Double)
    private class Fit(val quad: List<DoubleArray>, val area: Double)

    /** من صورة ملونة (بأي حجم: بنصغّرها). */
    fun detect(bitmap: Bitmap, maxSide: Int = 512): Quad? {
        // الحسابات متظبطة على صورة ضلعها الأكبر ≤ 512
        val s = min(maxSide, 512).toFloat() / max(bitmap.width, bitmap.height)
        val small = if (s < 1f) {
            Bitmap.createScaledBitmap(bitmap, max(1, (bitmap.width * s).roundToInt()), max(1, (bitmap.height * s).roundToInt()), true)
        } else bitmap
        val w = small.width
        val h = small.height
        if (w < 24 || h < 24) return null
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()
        return detectPixels(px, w, h)
    }

    /**
     * بطاقة/جواز: ممكن تكون ملوّنة (مش بيضا زي الورق)، فبندوّر على اللي مختلف عن لون السطح اللي تحتها،
     * ونختار الشكل اللي نسبته قريبة من نسبة الكارت الحقيقية.
     */
    fun detectCard(bitmap: Bitmap, aspect: Float, maxSide: Int = 512, guide: Quad? = null): Quad? = cards(bitmap, aspect, maxSide, guide).firstOrNull()

    /**
     * زي [detectCard] بس بيظبط الحواف بدقة على الصورة الكبيرة.
     * guide = إطار الكاميرا (الكارت لازم يكون في مكانه)، hint = آخر تحديد شافه المستخدم على الكاميرا.
     */
    fun findCard(bitmap: Bitmap, aspect: Float, guide: Quad? = null, hint: Quad? = null): Quad? {
        val c = cards(bitmap, aspect, guide = guide)
        val seeds = listOfNotNull(hint, guide, guide?.shrink(0.12f))
        val r = CardEdges.find(bitmap, aspect, c + seeds, guide)
        if (r != null && r.score > 0.3f) return r.quad
        // مفيش حواف واضحة: التحديد العادي لو نسبته مظبوطة، وإلا إطار الكاميرا أضمن
        val f = c.firstOrNull() ?: return null
        val sure = CardEdges.aspectError(f, bitmap.width, bitmap.height, aspect) < 0.08f && (guide != null || CardEdges.area(f) > 0.1f)
        return if (sure) f.shrink(0.018f) else null
    }

    /** كل الأشكال اللي ممكن تكون الكارت، الأحسن الأول. */
    private fun cards(bitmap: Bitmap, aspect: Float, maxSide: Int = 512, guide: Quad? = null): List<Quad> {
        val s = min(maxSide, 512).toFloat() / max(bitmap.width, bitmap.height)
        val small = if (s < 1f) {
            Bitmap.createScaledBitmap(bitmap, max(1, (bitmap.width * s).roundToInt()), max(1, (bitmap.height * s).roundToInt()), true)
        } else bitmap
        val w = small.width
        val h = small.height
        if (w < 24 || h < 24) return emptyList()
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()

        val cands = ArrayList<Quad>()
        detectPixels(px, w, h)?.let { cands.add(it) }
        // لون السطح = متوسط حواف الصورة
        val rw = max(2, (min(w, h) * 0.03f).roundToInt())
        val hr = IntArray(256); val hg = IntArray(256); val hb = IntArray(256)
        var n = 0
        for (y in 0 until h) for (x in 0 until w) {
            if (x >= rw && x < w - rw && y >= rw && y < h - rw) continue
            val c = px[y * w + x]
            hr[(c shr 16) and 0xFF]++; hg[(c shr 8) and 0xFF]++; hb[c and 0xFF]++; n++
        }
        val br = median(hr, n); val bg = median(hg, n); val bb = median(hb, n)
        val dist = IntArray(w * h) { i ->
            val c = px[i]
            ((abs(((c shr 16) and 0xFF) - br) + abs(((c shr 8) and 0xFF) - bg) + abs((c and 0xFF) - bb)) / 2).coerceAtMost(255)
        }
        // والمفارش المنقوشة ليها كذا لون: البعد عن أقرب لون فيها
        val multi = {
            val sf = CardEdges.surface(px, w, h, guide)
            if (sf.isEmpty()) IntArray(w * h) else IntArray(w * h) { i ->
                val c = px[i]
                (CardEdges.away(((c shr 16) and 0xFF).toFloat(), ((c shr 8) and 0xFF).toFloat(), (c and 0xFF).toFloat(), sf) * 1.5f).toInt().coerceAtMost(255)
            }
        }
        for ((make, levels) in listOf({ dist } to intArrayOf(28, 42, 62), multi to intArrayOf(16, 28, 48))) {
            // الكاميرا المباشرة: لو لقينا كارت خلاص مش محتاجين الطريقة التانية
            if (maxSide <= 320 && cands.any { CardEdges.aspectError(it, w, h, aspect) < 0.1f && (guide == null || CardEdges.near(it, guide)) }) break
            val map = make()
            val d = boxBlur(map, w, h, 2)
            val fine = boxBlur(IntArray(w * h) { i -> (map[i] * 2).coerceAtMost(255) }, w, h, 1)
            for (t in levels) {
                val f = fit(BooleanArray(w * h) { d[it] > t }, fine, w, h, votes = 0.5) ?: continue
                val q = Quad.ordered(f.quad.map { PointF(((it[0] + 0.5) / w).toFloat().coerceIn(0f, 1f), ((it[1] + 0.5) / h).toFloat().coerceIn(0f, 1f)) })
                if (valid(q, w.toFloat() / h)) cands.add(q)
            }
        }
        return cands.mapNotNull { q ->
            val e = CardEdges.aspectError(q, w, h, aspect)
            // الكارت لازم يبقى كله جوه الكادر: أي شكل لازق في حافة الصورة يبقى السطح مش الكارت
            val inside = q.points.all { it.x in 0.012f..0.988f && it.y in 0.012f..0.988f }
            if (e > 0.22f || !inside || (guide != null && !CardEdges.near(q, guide))) null else q to CardEdges.area(q) * (1f - 2f * e)
        }.sortedByDescending { it.second }.map { it.first }
    }

    fun detectPixels(px: IntArray, w: Int, h: Int): Quad? {
        val raw = IntArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val mn = min(r, min(g, b))
            val mx = max(r, max(g, b))
            raw[i] = (mn - 0.6f * (mx - mn)).roundToInt().coerceIn(0, 255)
        }
        val white = boxBlur(raw, w, h, 2)
        val fine = boxBlur(raw, w, h, 1)
        val t = otsu(white)
        val mask = BooleanArray(w * h) { white[it] > t }
        var best = fit(mask, fine, w, h)

        // لو الحواف فيها لون غامق لازق في طرف الورقة (هيدر/جدول) بنستعين بلون الخلفية
        val rw = max(2, (min(w, h) * 0.03f).roundToInt())
        val hr = IntArray(256); val hg = IntArray(256); val hb = IntArray(256)
        var ringN = 0
        var ringPaper = 0
        for (y in 0 until h) for (x in 0 until w) {
            if (x >= rw && x < w - rw && y >= rw && y < h - rw) continue
            val i = y * w + x
            ringN++
            if (mask[i]) ringPaper++
            val c = px[i]
            hr[(c shr 16) and 0xFF]++; hg[(c shr 8) and 0xFF]++; hb[c and 0xFF]++
        }
        if (best != null && ringN > 0 && ringPaper < ringN * 0.4f) {
            val br = median(hr, ringN); val bgc = median(hg, ringN); val bb = median(hb, ringN)
            val dist = IntArray(w * h) { i ->
                val c = px[i]
                (abs(((c shr 16) and 0xFF) - br) + abs(((c shr 8) and 0xFF) - bgc) + abs((c and 0xFF) - bb)) / 3
            }
            val d = boxBlur(dist, w, h, 2)
            val t2 = (otsu(d) * 0.5f).coerceIn(26f, 45f)
            val union = BooleanArray(w * h) { mask[it] || d[it] > t2 }
            // الحواف هنا بنظبطها على "البُعد عن لون الخلفية" (الهيدر الغامق مالوش حافة في البياض)
            val dFine = boxBlur(IntArray(w * h) { i -> max(fine[i], (dist[i] * 2).coerceAtMost(255)) }, w, h, 1)
            val alt = fit(union, dFine, w, h)
            if (alt != null) {
                val margin = 0.01 * max(w, h)
                val touches = alt.quad.any { it[0] < margin || it[1] < margin || it[0] > w - 1 - margin || it[1] > h - 1 - margin }
                if (!touches && alt.area >= best.area && alt.area <= best.area * 1.4) best = alt
            }
        }
        val q = best?.quad ?: fallbackQuad(mask, w, h) ?: return null
        val norm = q.map {
            PointF(((it[0] + 0.5) / w).toFloat().coerceIn(0f, 1f), ((it[1] + 0.5) / h).toFloat().coerceIn(0f, 1f))
        }
        val quad = Quad.ordered(norm)
        return if (valid(quad, w.toFloat() / h)) quad else null
    }

    // ───────────────────────── تركيب الرباعي ─────────────────────────

    /** votes = تخفيف شرط طول الضلع (الكارت ضلعه الصغير قصير في الصورة). */
    private fun fit(mask: BooleanArray, fine: IntArray, w: Int, h: Int, votes: Double = 1.0): Fit? {
        val r = max(2, (min(w, h) / 160f).roundToInt())
        val opened = dilate(erode(mask, w, h, r), w, h, r)
        val (compRaw, area) = largestComponent(opened, w, h) ?: return null
        if (area < w * h * 0.08f || area > w * h * 0.995f) return null
        val comp = fillHoles(compRaw, w, h)

        // نقط الحدود (من غير حافة الصورة نفسها)
        val ex = IntArray(w * h / 2 + 16)
        val ey = IntArray(ex.size)
        var n = 0
        for (y in 2 until h - 2) for (x in 2 until w - 2) {
            val i = y * w + x
            if (!comp[i]) continue
            if (!comp[i - 1] || !comp[i + 1] || !comp[i - w] || !comp[i + w]) {
                if (n < ex.size) { ex[n] = x; ey[n] = y; n++ }
            }
        }
        if (n < 20) return null
        val lines = ArrayList(houghLines(ex, ey, n, w, h, votes))
        lines.add(Line(Math.PI / 2, 0.0))
        lines.add(Line(Math.PI / 2, (h - 1).toDouble()))
        lines.add(Line(0.0, 0.0))
        lines.add(Line(0.0, (w - 1).toDouble()))

        // مجموع تراكمي لكل صف عشان نحسب التغطية بسرعة
        val pre = IntArray((w + 1) * h)
        for (y in 0 until h) {
            var acc = 0
            val b = y * (w + 1)
            for (x in 0 until w) { if (comp[y * w + x]) acc++; pre[b + x + 1] = acc }
        }

        val cos30 = cos(Math.toRadians(30.0))
        val cos50 = cos(Math.toRadians(50.0))
        val minIn = 0.08 * w * h
        val cands = ArrayList<Pair<Double, List<DoubleArray>>>()
        val nl = lines.size
        for (i in 0 until nl) for (j in i + 1 until nl) {
            if (abs(cos(lines[i].th - lines[j].th)) < cos30) continue
            for (k in 0 until nl) for (l in k + 1 until nl) {
                if (k == i || k == j || l == i || l == j) continue
                if (i > k || (i == k && j > l)) continue
                if (abs(cos(lines[i].th - lines[k].th)) > cos50 || abs(cos(lines[i].th - lines[l].th)) > cos50) continue
                if (abs(cos(lines[k].th - lines[l].th)) < cos30) continue
                val p = listOf(
                    inter(lines[i], lines[k]) ?: continue,
                    inter(lines[k], lines[j]) ?: continue,
                    inter(lines[j], lines[l]) ?: continue,
                    inter(lines[l], lines[i]) ?: continue,
                )
                if (p.any { it[0] < -0.03 * w || it[0] > 1.03 * w || it[1] < -0.03 * h || it[1] > 1.03 * h }) continue
                val q = order(p)
                if (!convexOk(q)) continue
                val (inC, out) = coverage(q, pre, w, h)
                if (inC < minIn) continue
                cands.add((inC - 2.5 * out) to q)
            }
        }
        if (cands.isEmpty()) return null
        cands.sortByDescending { it.first }
        val top = cands[0].first
        var bestScore = Double.NEGATIVE_INFINITY
        var bestQ: List<DoubleArray>? = null
        for ((f, q) in cands.take(8)) {
            if (f < 0.85 * top) break
            val (rq0, sup0) = refine(q, fine, w, h)
            val rq = rq0 ?: q
            val sup = if (rq0 != null) sup0 else refine(q, fine, w, h).second
            val (inC, out) = coverage(rq, pre, w, h)
            val score = (inC - 2.5 * out) * (0.4 + 0.6 * sup)
            if (score > bestScore) { bestScore = score; bestQ = rq }
        }
        val q = bestQ ?: return null
        val clamped = q.map { doubleArrayOf(it[0].coerceIn(0.0, w - 1.0), it[1].coerceIn(0.0, h - 1.0)) }
        return Fit(clamped, polyArea(clamped))
    }

    private fun houghLines(xs: IntArray, ys: IntArray, n: Int, w: Int, h: Int, votes: Double): List<Line> {
        val nth = 180
        val diag = ceil(hypot(w.toDouble(), h.toDouble())).toInt()
        val nr = 2 * diag + 1
        val cs = DoubleArray(nth) { cos(Math.PI * it / nth) }
        val sn = DoubleArray(nth) { sin(Math.PI * it / nth) }
        val acc = IntArray(nth * nr)
        for (p in 0 until n) {
            val x = xs[p].toDouble()
            val y = ys[p].toDouble()
            for (t in 0 until nth) {
                val r = (x * cs[t] + y * sn[t]).roundToInt() + diag
                acc[t * nr + r]++
            }
        }
        // تنعيم 3×3
        val sm = IntArray(nth * nr)
        for (t in 0 until nth) for (r in 1 until nr - 1) {
            var sum = 0
            for (dt in -1..1) {
                val tt = t + dt
                if (tt < 0 || tt >= nth) continue
                val b = tt * nr
                sum += acc[b + r - 1] + acc[b + r] + acc[b + r + 1]
            }
            sm[t * nr + r] = sum
        }
        val thr = 9.0 * max(12.0, 0.04 * max(w, h)) * votes
        val out = ArrayList<Line>()
        repeat(18) {
            var bi = -1
            var bv = 0
            for (i in sm.indices) if (sm[i] > bv) { bv = sm[i]; bi = i }
            if (bi < 0 || bv < thr) return out
            val t = bi / nr
            val r = bi % nr
            out.add(Line(Math.PI * t / nth, (r - diag).toDouble()))
            for (dt in -3..3) {
                var tt = t + dt
                var rr = r
                if (tt < 0) { tt += nth; rr = 2 * diag - r }
                if (tt >= nth) { tt -= nth; rr = 2 * diag - r }
                for (d in -6..6) {
                    val k = rr + d
                    if (k in 0 until nr) sm[tt * nr + k] = 0
                }
            }
        }
        return out
    }

    private fun inter(a: Line, b: Line): DoubleArray? {
        val c1 = cos(a.th); val s1 = sin(a.th)
        val c2 = cos(b.th); val s2 = sin(b.th)
        val det = c1 * s2 - s1 * c2
        if (abs(det) < 1e-6) return null
        return doubleArrayOf((a.rho * s2 - s1 * b.rho) / det, (c1 * b.rho - a.rho * c2) / det)
    }

    private fun lineThrough(p: DoubleArray, q: DoubleArray): Line {
        val dx = q[0] - p[0]
        val dy = q[1] - p[1]
        val len = hypot(dx, dy).coerceAtLeast(1e-9)
        val nx = -dy / len
        val ny = dx / len
        return Line(atan2(ny, nx), p[0] * nx + p[1] * ny)
    }

    private fun order(p: List<DoubleArray>): List<DoubleArray> {
        val cx = p.sumOf { it[0] } / 4
        val cy = p.sumOf { it[1] } / 4
        val s = p.sortedBy { atan2(it[1] - cy, it[0] - cx) }
        val start = s.indices.minBy { s[it][0] + s[it][1] }
        return List(4) { s[(start + it) % 4] }
    }

    private fun convexOk(q: List<DoubleArray>): Boolean {
        var pos = 0
        var neg = 0
        for (i in 0 until 4) {
            val a = q[i]; val b = q[(i + 1) % 4]; val c = q[(i + 2) % 4]
            val cr = (b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0])
            if (cr > 0) pos++ else if (cr < 0) neg++
        }
        if (!(pos == 4 || neg == 4)) return false
        for (i in 0 until 4) {
            val a = q[(i + 3) % 4]; val b = q[i]; val c = q[(i + 1) % 4]
            val v1x = a[0] - b[0]; val v1y = a[1] - b[1]
            val v2x = c[0] - b[0]; val v2y = c[1] - b[1]
            val d = sqrt((v1x * v1x + v1y * v1y) * (v2x * v2x + v2y * v2y))
            if (d < 1e-9) return false
            val ang = Math.toDegrees(acos(((v1x * v2x + v1y * v2y) / d).coerceIn(-1.0, 1.0)))
            if (ang < 40 || ang > 140) return false
        }
        return true
    }

    /** كام بكسل من الورقة جوه الرباعي، وكام بكسل خلفية دخل فيه. */
    private fun coverage(q: List<DoubleArray>, pre: IntArray, w: Int, h: Int): Pair<Double, Double> {
        val y0 = max(0, floor(q.minOf { it[1] }).toInt())
        val y1 = min(h - 1, ceil(q.maxOf { it[1] }).toInt())
        var inC = 0.0
        var out = 0.0
        for (y in y0..y1) {
            val yc = y + 0.5
            var lo = Double.POSITIVE_INFINITY
            var hi = Double.NEGATIVE_INFINITY
            for (e in 0 until 4) {
                val a = q[e]; val b = q[(e + 1) % 4]
                if ((a[1] <= yc && b[1] > yc) || (b[1] <= yc && a[1] > yc)) {
                    val x = a[0] + (yc - a[1]) * (b[0] - a[0]) / (b[1] - a[1])
                    if (x < lo) lo = x
                    if (x > hi) hi = x
                }
            }
            if (hi < lo) continue
            val xl = max(0, ceil(lo - 0.5).toInt())
            val xr = min(w - 1, floor(hi - 0.5).toInt())
            if (xr < xl) continue
            val b = y * (w + 1)
            val c = pre[b + xr + 1] - pre[b + xl]
            inC += c
            out += (xr - xl + 1) - c
        }
        return inC to out
    }

    private fun bil(img: IntArray, w: Int, h: Int, x0: Double, y0: Double): Double {
        val x = x0.coerceIn(0.0, w - 1.001)
        val y = y0.coerceIn(0.0, h - 1.001)
        val xi = x.toInt(); val yi = y.toInt()
        val fx = x - xi; val fy = y - yi
        val i = yi * w + xi
        return img[i] * (1 - fx) * (1 - fy) + img[i + 1] * fx * (1 - fy) + img[i + w] * (1 - fx) * fy + img[i + w + 1] * fx * fy
    }

    private fun onBorder(a: DoubleArray, b: DoubleArray, w: Int, h: Int): Boolean {
        val m = 3.0
        return (a[0] < m && b[0] < m) || (a[1] < m && b[1] < m) ||
            (a[0] > w - 1 - m && b[0] > w - 1 - m) || (a[1] > h - 1 - m && b[1] > h - 1 - m)
    }

    /** بيظبط كل ضلع على أقوى انتقال (ورقة فاتحة جوه ← خلفية برّه). بيرجع الرباعي الجديد ونسبة الحواف الواضحة. */
    private fun refine(q: List<DoubleArray>, fine: IntArray, w: Int, h: Int): Pair<List<DoubleArray>?, Double> {
        val cx = q.sumOf { it[0] } / 4
        val cy = q.sumOf { it[1] } / 4
        val lines = ArrayList<Line>(4)
        var supSum = 0.0
        for (side in 0 until 4) {
            val a = q[side]; val b = q[(side + 1) % 4]
            if (onBorder(a, b, w, h)) { lines.add(lineThrough(a, b)); supSum += 0.5; continue }
            val dx = b[0] - a[0]; val dy = b[1] - a[1]
            val len = hypot(dx, dy)
            if (len < 4) { lines.add(lineThrough(a, b)); continue }
            val tx = dx / len; val ty = dy / len
            var nx = -ty; var ny = tx
            if ((cx - (a[0] + b[0]) / 2) * nx + (cy - (a[1] + b[1]) / 2) * ny < 0) { nx = -nx; ny = -ny }
            val px = ArrayList<DoubleArray>()
            var cnt = 0
            var strong = 0
            for (k in 0 until 48) {
                val s = 0.08 + 0.84 * k / 47.0
                val bx = a[0] + dx * s; val by = a[1] + dy * s
                if (bx < 1 || bx > w - 2 || by < 1 || by > h - 2) continue
                cnt++
                var best = -1.0
                var bo = 0.0
                var off = -8.0
                while (off <= 8.0) {
                    val ox = bx + nx * off; val oy = by + ny * off
                    val v = bil(fine, w, h, ox + nx * 2.5, oy + ny * 2.5) - bil(fine, w, h, ox - nx * 2.5, oy - ny * 2.5)
                    if (v > best) { best = v; bo = off }
                    off += 0.5
                }
                if (best > 12) { strong++; px.add(doubleArrayOf(bx + nx * bo, by + ny * bo)) }
            }
            supSum += if (cnt > 0) strong.toDouble() / cnt else 0.0
            if (px.size >= max(8.0, 0.3 * cnt)) {
                var pts: List<DoubleArray> = px
                var mx = 0.0; var my = 0.0; var dirX = tx; var dirY = ty
                repeat(3) {
                    mx = pts.sumOf { it[0] } / pts.size
                    my = pts.sumOf { it[1] } / pts.size
                    var sxx = 0.0; var sxy = 0.0; var syy = 0.0
                    for (p in pts) { val ux = p[0] - mx; val uy = p[1] - my; sxx += ux * ux; sxy += ux * uy; syy += uy * uy }
                    val phi = 0.5 * atan2(2 * sxy, sxx - syy)
                    dirX = cos(phi); dirY = sin(phi)
                    val res = pts.map { abs((it[0] - mx) * -dirY + (it[1] - my) * dirX) }
                    val med = res.sorted()[res.size / 2]
                    val keep = pts.filterIndexed { i, _ -> res[i] < max(1.5, 2.5 * med) }
                    if (keep.size == pts.size || keep.size < 8) return@repeat
                    pts = keep
                }
                lines.add(lineThrough(doubleArrayOf(mx, my), doubleArrayOf(mx + dirX, my + dirY)))
            } else {
                lines.add(lineThrough(a, b))
            }
        }
        val sup = supSum / 4
        val p = (0 until 4).map { inter(lines[(it + 3) % 4], lines[it]) ?: return null to sup }
        val nq = order(p)
        if (!convexOk(nq)) return null to sup
        if (nq.any { it[0] < -0.03 * w || it[0] > 1.03 * w || it[1] < -0.03 * h || it[1] > 1.03 * h }) return null to sup
        return nq to sup
    }

    private fun polyArea(q: List<DoubleArray>): Double {
        var a = 0.0
        for (i in q.indices) { val p = q[i]; val r = q[(i + 1) % q.size]; a += p[0] * r[1] - r[0] * p[1] }
        return abs(a) / 2.0
    }

    // ───────────────────────── احتياطي: أكبر رباعي جوه الغلاف ─────────────────────────

    private fun fallbackQuad(mask: BooleanArray, w: Int, h: Int): List<DoubleArray>? {
        val r = max(2, (min(w, h) / 120f).roundToInt())
        val opened = dilate(erode(mask, w, h, r), w, h, r)
        val (label, area) = largestComponent(opened, w, h) ?: return null
        if (area < w * h * 0.10f || area > w * h * 0.995f) return null
        val pts = ArrayList<IntArray>(h * 2)
        for (yy in 0 until h) {
            var lo = -1
            var hi = -1
            val base = yy * w
            for (xx in 0 until w) if (label[base + xx]) { lo = xx; break }
            if (lo < 0) continue
            for (xx in w - 1 downTo 0) if (label[base + xx]) { hi = xx; break }
            pts.add(intArrayOf(lo, yy))
            if (hi != lo) pts.add(intArrayOf(hi, yy))
        }
        var hull = convexHull(pts)
        if (hull.size < 4) return null
        if (hull.size > 160) hull = simplify(hull, 1.5)
        val quad = maxAreaQuad(hull) ?: return null
        return quad.map { doubleArrayOf(it[0].toDouble(), it[1].toDouble()) }
    }

    private fun median(hist: IntArray, n: Int): Int {
        var acc = 0
        for (i in hist.indices) { acc += hist[i]; if (acc * 2 >= n) return i }
        return 128
    }

    private fun valid(q: Quad, aspect: Float): Boolean {
        val p = q.points.map { PointF(it.x * aspect, it.y) }
        for (i in 0 until 4) {
            val a = p[(i + 3) % 4]
            val b = p[i]
            val c = p[(i + 1) % 4]
            val v1x = a.x - b.x
            val v1y = a.y - b.y
            val v2x = c.x - b.x
            val v2y = c.y - b.y
            val d = sqrt((v1x * v1x + v1y * v1y) * (v2x * v2x + v2y * v2y))
            if (d < 1e-6f) return false
            val ang = Math.toDegrees(acos(((v1x * v2x + v1y * v2y) / d).coerceIn(-1f, 1f).toDouble()))
            if (ang < 35 || ang > 145) return false
        }
        return true
    }

    private fun boxBlur(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val tmp = IntArray(w * h)
        val out = IntArray(w * h)
        val k = 2 * r + 1
        for (y in 0 until h) {
            var sum = 0
            val base = y * w
            for (i in -r..r) sum += src[base + i.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[base + x] = sum / k
                sum += src[base + (x + r + 1).coerceAtMost(w - 1)] - src[base + (x - r).coerceAtLeast(0)]
            }
        }
        for (x in 0 until w) {
            var sum = 0
            for (i in -r..r) sum += tmp[i.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / k
                sum += tmp[(y + r + 1).coerceAtMost(h - 1) * w + x] - tmp[(y - r).coerceAtLeast(0) * w + x]
            }
        }
        return out
    }

    private fun otsu(v: IntArray): Int {
        val hist = LongArray(256)
        for (x in v) hist[x.coerceIn(0, 255)]++
        val total = v.size.toDouble()
        var sumAll = 0.0
        for (i in 0 until 256) sumAll += i * hist[i].toDouble()
        var wB = 0.0
        var sumB = 0.0
        var best = -1.0
        var t = 128
        for (i in 0 until 256) {
            wB += hist[i]
            if (wB == 0.0) continue
            val wF = total - wB
            if (wF == 0.0) break
            sumB += i * hist[i].toDouble()
            val mB = sumB / wB
            val mF = (sumAll - sumB) / wF
            val between = wB * wF * (mB - mF) * (mB - mF)
            if (between > best) { best = between; t = i }
        }
        return t
    }

    private fun erode(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray = morph(m, w, h, r, true)
    private fun dilate(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray = morph(m, w, h, r, false)

    private fun morph(m: BooleanArray, w: Int, h: Int, r: Int, erode: Boolean): BooleanArray {
        val tmp = BooleanArray(w * h)
        val out = BooleanArray(w * h)
        for (y in 0 until h) {
            val base = y * w
            for (x in 0 until w) {
                var v = erode
                val a = max(0, x - r)
                val b = min(w - 1, x + r)
                for (i in a..b) {
                    if (erode) { if (!m[base + i]) { v = false; break } } else { if (m[base + i]) { v = true; break } }
                }
                tmp[base + x] = v
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) {
                var v = erode
                val a = max(0, y - r)
                val b = min(h - 1, y + r)
                for (i in a..b) {
                    if (erode) { if (!tmp[i * w + x]) { v = false; break } } else { if (tmp[i * w + x]) { v = true; break } }
                }
                out[y * w + x] = v
            }
        }
        return out
    }

    private fun largestComponent(m: BooleanArray, w: Int, h: Int): Pair<BooleanArray, Int>? {
        val labels = IntArray(w * h)
        val queue = IntArray(w * h)
        var next = 0
        var bestLabel = 0
        var bestArea = 0
        for (start in m.indices) {
            if (!m[start] || labels[start] != 0) continue
            next++
            var head = 0
            var tail = 0
            queue[tail++] = start
            labels[start] = next
            while (head < tail) {
                val p = queue[head++]
                val x = p % w
                val y = p / w
                if (x > 0) { val q = p - 1; if (m[q] && labels[q] == 0) { labels[q] = next; queue[tail++] = q } }
                if (x < w - 1) { val q = p + 1; if (m[q] && labels[q] == 0) { labels[q] = next; queue[tail++] = q } }
                if (y > 0) { val q = p - w; if (m[q] && labels[q] == 0) { labels[q] = next; queue[tail++] = q } }
                if (y < h - 1) { val q = p + w; if (m[q] && labels[q] == 0) { labels[q] = next; queue[tail++] = q } }
            }
            if (tail > bestArea) { bestArea = tail; bestLabel = next }
        }
        if (bestLabel == 0) return null
        return BooleanArray(w * h) { labels[it] == bestLabel } to bestArea
    }

    /** يملا الفراغات اللي جوه المكوّن (الكلام والجداول الغامقة جوه الورقة). */
    private fun fillHoles(comp: BooleanArray, w: Int, h: Int): BooleanArray {
        val outside = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var tail = 0
        fun push(i: Int) { if (!comp[i] && !outside[i]) { outside[i] = true; queue[tail++] = i } }
        for (x in 0 until w) { push(x); push((h - 1) * w + x) }
        for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
        var head = 0
        while (head < tail) {
            val p = queue[head++]
            val x = p % w
            val y = p / w
            if (x > 0) push(p - 1)
            if (x < w - 1) push(p + 1)
            if (y > 0) push(p - w)
            if (y < h - 1) push(p + w)
        }
        return BooleanArray(w * h) { !outside[it] }
    }

    private fun cross(o: IntArray, a: IntArray, b: IntArray): Long =
        (a[0] - o[0]).toLong() * (b[1] - o[1]) - (a[1] - o[1]).toLong() * (b[0] - o[0])

    private fun convexHull(points: List<IntArray>): List<IntArray> {
        val pts = points.sortedWith(compareBy<IntArray> { it[0] }.thenBy { it[1] })
        if (pts.size < 3) return pts
        val lower = ArrayList<IntArray>()
        for (p in pts) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0) lower.removeAt(lower.size - 1)
            lower.add(p)
        }
        val upper = ArrayList<IntArray>()
        for (p in pts.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0) upper.removeAt(upper.size - 1)
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    private fun simplify(poly: List<IntArray>, eps: Double): List<IntArray> {
        if (poly.size < 8) return poly
        val keep = BooleanArray(poly.size)
        fun rec(a: Int, b: Int) {
            var maxD = 0.0
            var idx = -1
            val ax = poly[a][0].toDouble(); val ay = poly[a][1].toDouble()
            val bx = poly[b][0].toDouble(); val by = poly[b][1].toDouble()
            val len = sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay)).coerceAtLeast(1e-9)
            for (i in a + 1 until b) {
                val d = abs((bx - ax) * (ay - poly[i][1]) - (ax - poly[i][0]) * (by - ay)) / len
                if (d > maxD) { maxD = d; idx = i }
            }
            if (idx >= 0 && maxD > eps) { keep[idx] = true; rec(a, idx); rec(idx, b) }
        }
        val mid = poly.size / 2
        keep[0] = true; keep[mid] = true
        rec(0, mid)
        rec(mid, poly.size - 1)
        keep[poly.size - 1] = true
        return poly.filterIndexed { i, _ -> keep[i] }
    }

    private fun tri(a: IntArray, b: IntArray, c: IntArray): Double =
        abs((b[0] - a[0]).toDouble() * (c[1] - a[1]) - (b[1] - a[1]).toDouble() * (c[0] - a[0])) / 2.0

    private fun maxAreaQuad(hull: List<IntArray>): List<IntArray>? {
        val n = hull.size
        if (n < 4) return null
        var best = -1.0
        var res: List<IntArray>? = null
        for (i in 0 until n) {
            for (k in i + 2 until n) {
                if (i == 0 && k == n - 1) continue
                var bj = -1
                var bjA = -1.0
                for (j in i + 1 until k) {
                    val a = tri(hull[i], hull[j], hull[k])
                    if (a > bjA) { bjA = a; bj = j }
                }
                var bl = -1
                var blA = -1.0
                var l = k + 1
                while (l < i + n) {
                    val li = l % n
                    val a = tri(hull[i], hull[k], hull[li])
                    if (a > blA) { blA = a; bl = li }
                    l++
                }
                if (bj < 0 || bl < 0) continue
                val total = bjA + blA
                if (total > best) {
                    best = total
                    res = listOf(hull[i], hull[bj], hull[k], hull[bl])
                }
            }
        }
        return res
    }
}
