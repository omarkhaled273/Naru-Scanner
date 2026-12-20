package com.naru.scanner.scan

import android.graphics.Bitmap
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** أربع نقط الورقة بإحداثيات نسبية (0..1): فوق-شمال، فوق-يمين، تحت-يمين، تحت-شمال. */
data class Quad(val tl: PointF, val tr: PointF, val br: PointF, val bl: PointF) {
    val points: List<PointF> get() = listOf(tl, tr, br, bl)

    fun maxDelta(o: Quad): Float =
        points.zip(o.points).maxOf { (a, b) -> max(abs(a.x - b.x), abs(a.y - b.y)) }

    fun copyPoints(): Quad = Quad(PointF(tl.x, tl.y), PointF(tr.x, tr.y), PointF(br.x, br.y), PointF(bl.x, bl.y))

    companion object {
        val FULL = Quad(PointF(0f, 0f), PointF(1f, 0f), PointF(1f, 1f), PointF(0f, 1f))
        fun inset(f: Float) = Quad(PointF(f, f), PointF(1 - f, f), PointF(1 - f, 1 - f), PointF(f, 1 - f))

        /** يرتّب أي 4 نقط: أول نقطة أقرب واحدة لفوق-شمال، وبعدين مع عقارب الساعة. */
        fun ordered(pts: List<PointF>): Quad {
            val cx = pts.sumOf { it.x.toDouble() } / 4
            val cy = pts.sumOf { it.y.toDouble() } / 4
            val sorted = pts.sortedBy { atan2(it.y - cy, it.x - cx) } // من -π: شمال/فوق → مع عقارب الساعة (y لتحت)
            val start = sorted.indices.minBy { sorted[it].x + sorted[it].y }
            val r = List(4) { sorted[(start + it) % 4] }
            return Quad(r[0], r[1], r[2], r[3])
        }
    }
}

/**
 * اكتشاف حواف الورقة: الورقة غالباً أبيض/فاتح ولونها محايد، فبنستخدم "البياض" = أقل قناة لون،
 * Otsu للفصل، فتح مورفولوجي، أكبر مكوّن متصل، الغلاف المحدب، وبعدين أكبر رباعي جوّاه.
 */
object DocDetector {

    /** من صورة ملونة (بأي حجم: بنصغّرها). */
    fun detect(bitmap: Bitmap, maxSide: Int = 640): Quad? {
        val s = maxSide.toFloat() / max(bitmap.width, bitmap.height)
        val small = if (s < 1f) {
            Bitmap.createScaledBitmap(bitmap, max(1, (bitmap.width * s).roundToInt()), max(1, (bitmap.height * s).roundToInt()), true)
        } else bitmap
        val w = small.width
        val h = small.height
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()
        val white = IntArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            white[i] = min((c shr 16) and 0xFF, min((c shr 8) and 0xFF, c and 0xFF))
        }
        val blurred = boxBlur(white, w, h, 2)
        val mask = BooleanArray(w * h).also { m -> val t = otsu(blurred); for (i in m.indices) m[i] = blurred[i] > t }
        var best = quadFromMask(mask, w, h) ?: return null

        // لو حواف الورقة فيها لون غامق (هيدر/جدول لازق في الحافة) بنستعين بلون الخلفية.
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
        if (ringN > 0 && ringPaper < ringN * 0.4f) {
            val br = median(hr, ringN); val bgc = median(hg, ringN); val bb = median(hb, ringN)
            val dist = IntArray(w * h) { i ->
                val c = px[i]
                (abs(((c shr 16) and 0xFF) - br) + abs(((c shr 8) and 0xFF) - bgc) + abs((c and 0xFF) - bb)) / 3
            }
            val d = boxBlur(dist, w, h, 2)
            val t2 = (otsu(d) * 0.5f).coerceIn(26f, 45f)
            val union = BooleanArray(w * h) { mask[it] || d[it] > t2 }
            val alt = quadFromMask(union, w, h)
            if (alt != null) {
                val margin = 0.01f * max(w, h)
                val touches = alt.first.any { it[0] < margin || it[1] < margin || it[0] > w - 1 - margin || it[1] > h - 1 - margin }
                if (!touches && alt.second >= best.second && alt.second <= best.second * 1.4) best = alt
            }
        }
        return finish(best.first, w, h)
    }

    /** من قناة الإضاءة (Y) بتاعة الكاميرا (للعرض اللايف). */
    fun detectLuma(y: ByteArray, width: Int, height: Int, rowStride: Int, step: Int): Quad? {
        val w = width / step
        val h = height / step
        if (w < 16 || h < 16) return null
        val score = IntArray(w * h)
        for (yy in 0 until h) {
            val row = yy * step * rowStride
            for (xx in 0 until w) score[yy * w + xx] = y[row + xx * step].toInt() and 0xFF
        }
        return detectScore(score, w, h)
    }

    fun detectScore(raw: IntArray, w: Int, h: Int): Quad? {
        val score = boxBlur(raw, w, h, 2)
        val t = otsu(score)
        val mask = BooleanArray(w * h) { score[it] > t }
        val q = quadFromMask(mask, w, h) ?: return null
        return finish(q.first, w, h)
    }

    private fun median(hist: IntArray, n: Int): Int {
        var acc = 0
        for (i in hist.indices) { acc += hist[i]; if (acc * 2 >= n) return i }
        return 128
    }

    private fun finish(quad: List<IntArray>, w: Int, h: Int): Quad? {
        val norm = quad.map { PointF((it[0] + 0.5f) / w, (it[1] + 0.5f) / h) }
        val q = Quad.ordered(norm)
        return if (valid(q, w.toFloat() / h)) q else null
    }

    /** أكبر مكوّن → الغلاف المحدب → أكبر رباعي. بيرجع النقط بالبكسل والمساحة. */
    private fun quadFromMask(mask: BooleanArray, w: Int, h: Int): Pair<List<IntArray>, Double>? {
        val r = max(2, (min(w, h) / 120f).roundToInt())
        val opened = dilate(erode(mask, w, h, r), w, h, r)
        val comp = largestComponent(opened, w, h) ?: return null
        val (label, area) = comp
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
        var a = 0.0
        for (i in 0 until 4) {
            val p = quad[i]; val q = quad[(i + 1) % 4]
            a += p[0].toDouble() * q[1] - q[0].toDouble() * p[1]
        }
        return quad to abs(a) / 2.0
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

    /** min/max على مربع (منفصل: صفوف ثم أعمدة). */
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

    /** أكبر مكوّن متصل (4 اتجاهات). */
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

    /** تبسيط مضلع مقفول (Douglas–Peucker). */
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

    /** أكبر رباعي رؤوسه من رؤوس الغلاف. */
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
