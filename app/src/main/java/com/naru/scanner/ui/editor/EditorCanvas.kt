package com.naru.scanner.ui.editor

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Tool { SELECT, TEXT, SIGN, PEN, SHAPE, MARK, NOTE, IMAGE, COVER, REDACT, PAGES }

/** حالة العرض (زوم + مكان الصفحة على الشاشة). */
class ViewState {
    var zoom by mutableFloatStateOf(1f)
    var ox by mutableFloatStateOf(Float.NaN)
    var oy by mutableFloatStateOf(Float.NaN)
    var size by mutableStateOf(IntSize.Zero)

    /** أكبر طول اتشاف للمساحة: لما لوحة الخصائص تفتح الصفحة مابتصغرش ولا بتتحرك تحت صباعك. */
    var refH by mutableFloatStateOf(0f)
    var fit by mutableFloatStateOf(1f)

    fun reset() { zoom = 1f; ox = Float.NaN; oy = Float.NaN }

    fun onSize(sz: IntSize) {
        if (sz.width != size.width) refH = sz.height.toFloat() else refH = maxOf(refH, sz.height.toFloat())
        size = sz
    }
}

/** بيخلي الصفحة جوه المساحة الظاهرة بأقل حركة ممكنة. */
fun clampAxis(o: Float, view: Float, content: Float, m: Float): Float {
    val a = m
    val b = view - m - content
    return o.coerceIn(minOf(a, b), maxOf(a, b))
}

/** تحويل من points الصفحة للشاشة وبالعكس (فيه لف الصفحة). */
class PageView(val page: EPage, val vs: ViewState, val marginPx: Float) {
    val dispW = if (page.rot % 180 == 0) page.wPt else page.hPt
    val dispH = if (page.rot % 180 == 0) page.hPt else page.wPt
    val W = vs.size.width.toFloat()
    val H = vs.size.height.toFloat()
    private val refH = maxOf(vs.refH, H)
    val fit = min((W - 2 * marginPx) / dispW, (refH - 2 * marginPx) / dispH).coerceAtLeast(0.01f)
    val s = fit * vs.zoom
    val dw = dispW * s
    val dh = dispH * s
    val ox = clampAxis(if (vs.ox.isNaN()) (W - dw) / 2f else vs.ox, W, dw, marginPx)
    val oy = clampAxis(if (vs.oy.isNaN()) (refH - dh) / 2f else vs.oy, H, dh, marginPx)
    val m = android.graphics.Matrix().apply {
        postRotate(page.rot.toFloat())
        when (page.rot) {
            90 -> postTranslate(page.hPt, 0f)
            180 -> postTranslate(page.wPt, page.hPt)
            270 -> postTranslate(0f, page.wPt)
        }
        postScale(s, s)
        postTranslate(ox, oy)
    }
    private val inv = android.graphics.Matrix().also { m.invert(it) }

    /** الصفحة أكبر من المساحة الظاهرة (متكبّرة أو اللوحة مغطية جزء). */
    val pannable: Boolean get() = dw > W - 2 * marginPx + 1f || dh > H - 2 * marginPx + 1f

    fun toPt(p: Offset): Offset {
        val a = floatArrayOf(p.x, p.y)
        inv.mapPoints(a)
        return Offset(a[0], a[1])
    }

    fun toScreen(x: Float, y: Float): Offset {
        val a = floatArrayOf(x, y)
        m.mapPoints(a)
        return Offset(a[0], a[1])
    }
}

private sealed class Mode {
    data object None : Mode()
    data object Pan : Mode()
    class Move(val id: Long, val wasSelected: Boolean) : Mode() { var cp = false }
    class Handle(val h: Int, val item0: EItem) : Mode() { var cp = false }
    class Draw(val pts: ArrayList<Float>) : Mode()
    class Create(val start: Offset) : Mode() { var end: Offset = start }
    data object Tap : Mode()
}

/** المساحة اللي بيتعدّل فيها: صفحة واحدة + العناصر + المقابض. */
@Composable
fun EditorCanvas(
    state: EditorState,
    page: EPage,
    bitmap: Bitmap?,
    vs: ViewState,
    tool: Tool,
    styles: ToolStyles,
    selectedId: Long?,
    accent: Color,
    onSelect: (Long?) -> Unit,
    onPlace: (Tool, Float, Float) -> Unit,
    onEditItem: (EItem) -> Unit,
    onCreated: (EItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val margin = with(density) { 14.dp.toPx() }
    val handleR = with(density) { 22.dp.toPx() }
    val noteSize = with(density) { 26.dp.toPx() }
    val rotOff = with(density) { 34.dp.toPx() }
    val slopPx = LocalViewConfiguration.current.touchSlop
    var preview by remember { mutableStateOf<EItem?>(null) }
    var drawPts by remember { mutableStateOf<FloatArray?>(null) }
    var lastPen by remember { mutableStateOf<Pair<Long, Long>?>(null) } // (itemId, time)
    var lastTap by remember { mutableStateOf(0L to Offset.Zero) }

    val toolNow by rememberUpdatedState(tool)
    val selNow by rememberUpdatedState(selectedId)
    val pageNow by rememberUpdatedState(page)
    val bitmapNow by rememberUpdatedState(bitmap)
    val stylesNow by rememberUpdatedState(styles)
    val onSelectNow by rememberUpdatedState(onSelect)
    val onPlaceNow by rememberUpdatedState(onPlace)
    val onEditNow by rememberUpdatedState(onEditItem)
    val onCreatedNow by rememberUpdatedState(onCreated)

    fun view() = PageView(pageNow, vs, margin)

    fun zoomBy(k: Float, c: Offset) {
        val v = view()
        val z1 = (vs.zoom * k).coerceIn(1f, 6f)
        if (z1 <= 1.001f) { vs.reset(); return }
        val kk = z1 / vs.zoom
        val nox = c.x - (c.x - v.ox) * kk
        val noy = c.y - (c.y - v.oy) * kk
        vs.zoom = z1
        val v2 = view()
        vs.ox = clampAxis(nox, v2.W, v2.dw, margin)
        vs.oy = clampAxis(noy, v2.H, v2.dh, margin)
    }

    fun panBy(d: Offset) {
        val v = view()
        if (!v.pannable) return
        vs.ox = clampAxis(v.ox + d.x, v.W, v.dw, margin)
        vs.oy = clampAxis(v.oy + d.y, v.H, v.dh, margin)
    }

    fun handles(it: EItem, v: PageView): List<Offset> {
        if (it.isLine) return listOf(v.toScreen(it.x, it.y), v.toScreen(it.x + it.w, it.y + it.h))
        if (it.type == ItemType.NOTE) return emptyList()
        val c = it.corners().map { p -> v.toScreen(p[0], p[1]) }
        val mids = (0 until 4).map { i -> (c[i] + c[(i + 1) % 4]) / 2f }
        val list = ArrayList<Offset>(9)
        list.addAll(c) // 0..3
        list.addAll(mids) // 4 = فوق, 5 = يمين, 6 = تحت, 7 = شمال
        // مقبض اللف: بره الضلع اللي فوق
        val center = (c[0] + c[2]) / 2f
        val dir = mids[0] - center
        val len = dir.getDistance().coerceAtLeast(1f)
        list.add(mids[0] + dir / len * rotOff)
        return list
    }

    fun hitHandle(it: EItem, v: PageView, p: Offset): Int {
        val hs = handles(it, v)
        var best = -1
        var bd = handleR
        hs.forEachIndexed { i, h ->
            if (!it.rotatable && i == 8) return@forEachIndexed
            val d = (h - p).getDistance()
            if (d < bd) { bd = d; best = i }
        }
        return best
    }

    fun topHit(items: List<EItem>, pt: Offset, slopPt: Float): EItem? =
        items.lastOrNull { it.type == ItemType.NOTE && it.contains(pt.x, pt.y, slopPt * 1.5f) }
            ?: items.lastOrNull { it.type != ItemType.NOTE && it.contains(pt.x, pt.y, slopPt) }

    fun resize(it0: EItem, h: Int, p: Offset): EItem {
        if (it0.isLine) {
            return if (h == 0) it0.copy(x = p.x, y = p.y, w = it0.x + it0.w - p.x, h = it0.y + it0.h - p.y)
            else it0.copy(w = p.x - it0.x, h = p.y - it0.y)
        }
        if (h == 8) {
            var a = Math.toDegrees(atan2((p.y - it0.cy).toDouble(), (p.x - it0.cx).toDouble())).toFloat() + 90f
            while (a > 180f) a -= 360f
            while (a <= -180f) a += 360f
            val snap = (a / 45f).roundToInt() * 45f
            if (abs(a - snap) < 4f) a = snap
            return it0.copy(rot = a)
        }
        val minS = 6f
        val lp = it0.toLocal(p.x, p.y)
        val l0 = it0.x; val t0 = it0.y; val r0 = it0.x + it0.w; val b0 = it0.y + it0.h
        var l = l0; var t = t0; var r = r0; var b = b0
        when (h) {
            0 -> { l = min(lp[0], r0 - minS); t = min(lp[1], b0 - minS) }
            1 -> { r = max(lp[0], l0 + minS); t = min(lp[1], b0 - minS) }
            2 -> { r = max(lp[0], l0 + minS); b = max(lp[1], t0 + minS) }
            3 -> { l = min(lp[0], r0 - minS); b = max(lp[1], t0 + minS) }
            4 -> t = min(lp[1], b0 - minS)
            5 -> r = max(lp[0], l0 + minS)
            6 -> b = max(lp[1], t0 + minS)
            7 -> l = min(lp[0], r0 - minS)
        }
        if (it0.lockRatio && h in 0..3 && it0.w > 0 && it0.h > 0) {
            val k = max((r - l) / it0.w, (b - t) / it0.h)
            val nw = it0.w * k
            val nh = it0.h * k
            when (h) {
                0 -> { l = r0 - nw; t = b0 - nh }
                1 -> { r = l0 + nw; t = b0 - nh }
                2 -> { r = l0 + nw; b = t0 + nh }
                3 -> { l = r0 - nw; b = t0 + nh }
            }
        }
        val nw = r - l
        val nh = b - t
        val lc = floatArrayOf((l + r) / 2f, (t + b) / 2f)
        val gc = if (it0.rot == 0f) lc else rotateAround(lc[0], lc[1], it0.cx, it0.cy, it0.rot)
        var out = it0.copy(x = gc[0] - nw / 2f, y = gc[1] - nh / 2f, w = nw, h = nh)
        if (out.type == ItemType.TEXT) {
            out = if (h == 5 || h == 7) {
                // تغيير العرض بيعيد ترتيب السطور، والطول بيتظبط لوحده
                if (out.autoH) {
                    val ch = TextLayouts.contentHeight(out)
                    out.copy(y = out.cy - ch / 2f, h = ch)
                } else out
            } else out.copy(autoH = false)
        }
        return out
    }

    fun commitStroke(pts: FloatArray) {
        if (pts.size < 2) return
        val st = stylesNow.penStyle()
        val pad = st.stroke
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (i in pts.indices step 2) {
            minX = min(minX, pts[i]); maxX = max(maxX, pts[i]); minY = min(minY, pts[i + 1]); maxY = max(maxY, pts[i + 1])
        }
        val now = System.currentTimeMillis()
        val pg = pageNow
        // ضربات القلم المتتالية بنفس الشكل بتتجمع في عنصر واحد (كلمة/رسمة)
        val prev = lastPen?.let { (id, t) -> if (now - t < 1500) state.doc.items.firstOrNull { it.id == id && it.page == pg.key } else null }
        val same = prev != null && prev.color == st.color && prev.stroke == st.stroke && prev.marker == st.marker && prev.opacity == st.opacity
        if (same && prev != null) {
            val nx0 = min(prev.x, minX - pad); val ny0 = min(prev.y, minY - pad)
            val nx1 = max(prev.x + prev.w, maxX + pad); val ny1 = max(prev.y + prev.h, maxY + pad)
            val nw = max(1f, nx1 - nx0); val nh = max(1f, ny1 - ny0)
            val old = prev.strokes.map { s -> FloatArray(s.size) { i -> if (i % 2 == 0) (prev.x + s[i] * prev.w - nx0) / nw else (prev.y + s[i] * prev.h - ny0) / nh } }
            val add = FloatArray(pts.size) { i -> if (i % 2 == 0) (pts[i] - nx0) / nw else (pts[i] - ny0) / nh }
            state.updateItem(prev.id) { it.copy(x = nx0, y = ny0, w = nw, h = nh, strokes = old + listOf(add)) }
            lastPen = prev.id to now
        } else {
            val x0 = minX - pad; val y0 = minY - pad
            val w = max(1f, maxX - minX + 2 * pad); val h = max(1f, maxY - minY + 2 * pad)
            val norm = FloatArray(pts.size) { i -> if (i % 2 == 0) (pts[i] - x0) / w else (pts[i] - y0) / h }
            val item = st.copy(id = state.newId(), page = pg.key, x = x0, y = y0, w = w, h = h, strokes = listOf(norm))
            state.commit { d -> d.copy(items = d.items + item) }
            lastPen = item.id to now
        }
    }

    fun paperColor(x: Float, y: Float, w: Float, h: Float): Int {
        val b = bitmapNow ?: return android.graphics.Color.WHITE
        val pg = pageNow
        val k = b.width / pg.wPt
        val samples = ArrayList<Int>()
        fun sample(px: Float, py: Float) {
            val ix = (px * k).roundToInt(); val iy = (py * k).roundToInt()
            if (ix in 0 until b.width && iy in 0 until b.height) samples.add(b.getPixel(ix, iy))
        }
        for (i in 0..12) {
            val f = i / 12f
            sample(x + w * f, y - 2f); sample(x + w * f, y + h + 2f)
            sample(x - 2f, y + h * f); sample(x + w + 2f, y + h * f)
        }
        if (samples.isEmpty()) return android.graphics.Color.WHITE
        // أفتح نص من العينات (الورق مش الكلام)
        val sorted = samples.sortedByDescending { luma(it) }
        val top = sorted.take(max(1, sorted.size / 2))
        val r = top.map { android.graphics.Color.red(it) }.sorted()[top.size / 2]
        val g = top.map { android.graphics.Color.green(it) }.sorted()[top.size / 2]
        val bl = top.map { android.graphics.Color.blue(it) }.sorted()[top.size / 2]
        return android.graphics.Color.rgb(r, g, bl)
    }

    fun commitCreate(t: Tool, a: Offset, b: Offset, moved: Boolean) {
        val pg = pageNow
        val st = stylesNow
        val id = state.newId()
        val item: EItem? = when (t) {
            Tool.SHAPE -> {
                val sh = st.shape
                if (sh.shape == ShapeKind.LINE || sh.shape == ShapeKind.ARROW) {
                    if (moved) sh.copy(id = id, page = pg.key, x = a.x, y = a.y, w = b.x - a.x, h = b.y - a.y)
                    else sh.copy(id = id, page = pg.key, x = a.x - 50f, y = a.y, w = 100f, h = 0f)
                } else {
                    val small = sh.shape == ShapeKind.CHECK || sh.shape == ShapeKind.CROSS
                    if (moved && abs(b.x - a.x) > 4f && abs(b.y - a.y) > 4f) {
                        sh.copy(id = id, page = pg.key, x = min(a.x, b.x), y = min(a.y, b.y), w = abs(b.x - a.x), h = abs(b.y - a.y))
                    } else {
                        val w = if (small) 22f else if (sh.shape == ShapeKind.ELLIPSE) 80f else 110f
                        val h = if (small) 22f else if (sh.shape == ShapeKind.ELLIPSE) 80f else 70f
                        sh.copy(id = id, page = pg.key, x = a.x - w / 2, y = a.y - h / 2, w = w, h = h)
                    }
                }
            }
            Tool.MARK -> {
                if (!moved) null else {
                    val lineH = (pg.wPt * 0.022f).coerceIn(8f, 20f)
                    val x0 = min(a.x, b.x)
                    val w = max(8f, abs(b.x - a.x))
                    if (abs(b.y - a.y) < lineH * 0.8f) {
                        st.mark.copy(id = id, page = pg.key, x = x0, y = (a.y + b.y) / 2f - lineH / 2f, w = w, h = lineH)
                    } else {
                        st.mark.copy(id = id, page = pg.key, x = x0, y = min(a.y, b.y), w = w, h = abs(b.y - a.y))
                    }
                }
            }
            Tool.REDACT -> {
                if (!moved || abs(b.x - a.x) < 3f || abs(b.y - a.y) < 3f) null
                else st.redact.copy(id = id, page = pg.key, x = min(a.x, b.x), y = min(a.y, b.y), w = abs(b.x - a.x), h = abs(b.y - a.y))
            }
            Tool.COVER -> {
                if (!moved || abs(b.x - a.x) < 3f || abs(b.y - a.y) < 3f) null else {
                    val x0 = min(a.x, b.x); val y0 = min(a.y, b.y); val w = abs(b.x - a.x); val h = abs(b.y - a.y)
                    val fill = if (st.coverAuto) paperColor(x0, y0, w, h) else st.cover.fill
                    st.cover.copy(id = id, page = pg.key, x = x0, y = y0, w = w, h = h, fill = fill)
                }
            }
            else -> null
        }
        if (item != null) {
            state.commit { d -> d.copy(items = d.items + item) }
            onCreatedNow(item)
        }
    }

    Canvas(
        modifier
            .fillMaxSize()
            .testTag("editorCanvas")
            .onSizeChanged { sz -> if (sz != vs.size) vs.onSize(sz) }
            .pointerInput(page.key, page.rot) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var v = view()
                    val startPt = v.toPt(down.position)
                    val slopPt = 10.dp.toPx() / v.s
                    val items = state.doc.itemsOn(pageNow.key)
                    val sel = items.firstOrNull { it.id == selNow }
                    val t = toolNow
                    val hh = if (sel != null) hitHandle(sel, v, down.position) else -1
                    var mode: Mode = when {
                        hh >= 0 && sel != null -> Mode.Handle(hh, sel)
                        t == Tool.PEN -> Mode.Draw(arrayListOf(startPt.x, startPt.y))
                        t == Tool.SHAPE || t == Tool.MARK || t == Tool.COVER || t == Tool.REDACT ->
                            if (sel != null && sel.contains(startPt.x, startPt.y, slopPt)) Mode.Move(sel.id, true) else Mode.Create(startPt)
                        else -> {
                            val hit = topHit(items, startPt, slopPt)
                            when {
                                hit != null -> { val was = hit.id == selNow; onSelectNow(hit.id); Mode.Move(hit.id, was) }
                                t == Tool.TEXT || t == Tool.NOTE -> Mode.Tap
                                else -> Mode.Pan
                            }
                        }
                    }
                    if (mode is Mode.Draw) drawPts = floatArrayOf(startPt.x, startPt.y)
                    var multi = false
                    var last = down.position
                    var lastC = Offset.Zero
                    var lastSpan = 0f
                    var moved = false
                    var upPos = down.position
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            upPos = ev.changes.firstOrNull()?.position ?: last
                            break
                        }
                        if (pressed.size >= 2) {
                            val c = pressed.fold(Offset.Zero) { acc, ch -> acc + ch.position } / pressed.size.toFloat()
                            val span = pressed.sumOf { (it.position - c).getDistance().toDouble() }.toFloat() / pressed.size
                            if (!multi) {
                                multi = true
                                if (mode is Mode.Draw || mode is Mode.Create) { drawPts = null; preview = null }
                                mode = Mode.None
                            } else {
                                if (lastSpan > 1f && span > 1f) zoomBy(span / lastSpan, c)
                                panBy(c - lastC)
                            }
                            lastC = c
                            lastSpan = span
                            ev.changes.forEach { it.consume() }
                            continue
                        }
                        if (multi) { ev.changes.forEach { it.consume() }; continue }
                        val ch = pressed[0]
                        val pos = ch.position
                        if (!moved && (pos - down.position).getDistance() > slopPx) moved = true
                        v = view()
                        when (val md = mode) {
                            Mode.Pan -> if (moved) panBy(pos - last)
                            is Mode.Move -> if (moved) {
                                if (!md.cp) { state.checkpoint(); md.cp = true }
                                val d = v.toPt(pos) - v.toPt(last)
                                state.updateItem(md.id, record = false) { it.copy(x = it.x + d.x, y = it.y + d.y) }
                            }
                            is Mode.Handle -> if (moved) {
                                if (!md.cp) { state.checkpoint(); md.cp = true }
                                val r = resize(md.item0, md.h, v.toPt(pos))
                                state.updateItem(md.item0.id, record = false) { r }
                            }
                            is Mode.Draw -> {
                                val p = v.toPt(pos)
                                val n = md.pts.size
                                if (hypot(p.x - md.pts[n - 2], p.y - md.pts[n - 1]) > 0.5f / max(0.2f, v.s / 3f)) {
                                    md.pts.add(p.x); md.pts.add(p.y)
                                    drawPts = md.pts.toFloatArray()
                                }
                            }
                            is Mode.Create -> {
                                md.end = v.toPt(pos)
                                if (moved) preview = previewFor(t, md.start, md.end, stylesNow, pageNow)
                            }
                            else -> Unit
                        }
                        last = pos
                        ch.consume()
                    }
                    // ───── نهاية اللمسة ─────
                    if (multi) { drawPts = null; preview = null; return@awaitEachGesture }
                    v = view()
                    when (val md = mode) {
                        Mode.Pan -> if (!moved) {
                            val now = System.currentTimeMillis()
                            val (lt, lp) = lastTap
                            if (now - lt < 320 && (lp - upPos).getDistance() < 60f) {
                                if (vs.zoom > 1.05f) vs.reset() else zoomBy(2.5f, upPos)
                                lastTap = 0L to Offset.Zero
                            } else {
                                lastTap = now to upPos
                                onSelectNow(null)
                            }
                        }
                        is Mode.Move -> if (!moved && md.wasSelected) {
                            state.doc.items.firstOrNull { it.id == md.id }?.let { onEditNow(it) }
                        }
                        is Mode.Draw -> {
                            commitStroke(md.pts.toFloatArray())
                            drawPts = null
                        }
                        is Mode.Create -> {
                            preview = null
                            commitCreate(t, md.start, md.end, moved)
                        }
                        Mode.Tap -> if (!moved) onPlaceNow(t, startPt.x, startPt.y)
                        else -> Unit
                    }
                }
            },
    ) {
        if (vs.size.width == 0) return@Canvas
        val v = PageView(page, vs, margin)
        vs.fit = v.fit
        val items = state.doc.itemsOn(page.key)
        drawIntoCanvas { cc ->
            val nc = cc.nativeCanvas
            nc.save()
            nc.concat(v.m)
            val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(90, 0, 0, 0) }
            val off = 3f / v.s
            nc.drawRect(-off, -off + off * 1.5f, page.wPt + off, page.hPt + off * 2.5f, sh)
            nc.drawRect(0f, 0f, page.wPt, page.hPt, Paint().apply { color = android.graphics.Color.WHITE })
            bitmap?.let { nc.drawBitmap(it, null, RectF(0f, 0f, page.wPt, page.hPt), Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)) }
            for (it in items) Painter.draw(nc, it, v.s)
            preview?.let { Painter.draw(nc, it, v.s) }
            drawPts?.let { pts ->
                val st = styles.penStyle()
                val p = Painter.strokePaint(st.color, st.stroke, if (st.marker) st.opacity * 0.42f else st.opacity)
                if (st.marker) Painter.multiply(p)
                nc.drawPath(Painter.smoothPath(pts, 0f, 0f, 1f, 1f), p)
            }
            nc.restore()
            for (it in items) if (it.type == ItemType.NOTE) {
                val sp = v.toScreen(it.x, it.y)
                Painter.drawNoteIcon(nc, sp.x, sp.y, noteSize, it.color, it.id == selectedId)
            }
        }
        // التحديد والمقابض
        val sel = items.firstOrNull { it.id == selectedId } ?: return@Canvas
        if (sel.type == ItemType.NOTE) return@Canvas
        val hs = handles(sel, v)
        val stroke = 1.5.dp.toPx()
        if (sel.isLine) {
            drawLine(accent, hs[0], hs[1], strokeWidth = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
            hs.forEach { h ->
                drawCircle(Color.White, 9.dp.toPx(), h)
                drawCircle(accent, 9.dp.toPx(), h, style = Stroke(2.5.dp.toPx()))
            }
            return@Canvas
        }
        val outline = androidx.compose.ui.graphics.Path().apply {
            moveTo(hs[0].x, hs[0].y); lineTo(hs[1].x, hs[1].y); lineTo(hs[2].x, hs[2].y); lineTo(hs[3].x, hs[3].y); close()
        }
        drawPath(outline, accent, style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))))
        if (sel.rotatable) {
            drawLine(accent, hs[4], hs[8], strokeWidth = stroke)
            drawCircle(accent, 13.dp.toPx(), hs[8])
            // سهم اللف
            val r = 6.dp.toPx()
            drawArc(
                Color.White, startAngle = -60f, sweepAngle = 280f, useCenter = false,
                topLeft = hs[8] - Offset(r, r), size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                style = Stroke(2.dp.toPx()),
            )
        }
        val minEdge = 46.dp.toPx()
        for (i in 0 until 8) {
            val h = hs[i]
            // المقابض اللي في النص بتختفي لو العنصر صغير على الشاشة (عشان مايزحموش)
            if (i >= 4) {
                val a = hs[i - 4]
                val b = hs[(i - 3) % 4]
                if ((a - b).getDistance() < minEdge) continue
            }
            if (i < 4) {
                drawCircle(Color.White, 8.dp.toPx(), h)
                drawCircle(accent, 8.dp.toPx(), h, style = Stroke(2.5.dp.toPx()))
            } else {
                drawCircle(accent, 5.5.dp.toPx(), h)
                drawCircle(Color.White, 5.5.dp.toPx(), h, style = Stroke(1.5.dp.toPx()))
            }
        }
    }
}

private fun previewFor(t: Tool, a: Offset, b: Offset, st: ToolStyles, pg: EPage): EItem? = when (t) {
    Tool.SHAPE -> {
        val sh = st.shape
        if (sh.shape == ShapeKind.LINE || sh.shape == ShapeKind.ARROW) sh.copy(page = pg.key, x = a.x, y = a.y, w = b.x - a.x, h = b.y - a.y)
        else sh.copy(page = pg.key, x = min(a.x, b.x), y = min(a.y, b.y), w = abs(b.x - a.x), h = abs(b.y - a.y))
    }
    Tool.MARK -> {
        val lineH = (pg.wPt * 0.022f).coerceIn(8f, 20f)
        if (abs(b.y - a.y) < lineH * 0.8f) st.mark.copy(page = pg.key, x = min(a.x, b.x), y = (a.y + b.y) / 2 - lineH / 2, w = abs(b.x - a.x), h = lineH)
        else st.mark.copy(page = pg.key, x = min(a.x, b.x), y = min(a.y, b.y), w = abs(b.x - a.x), h = abs(b.y - a.y))
    }
    Tool.REDACT -> st.redact.copy(page = pg.key, x = min(a.x, b.x), y = min(a.y, b.y), w = abs(b.x - a.x), h = abs(b.y - a.y))
    Tool.COVER -> st.cover.copy(page = pg.key, x = min(a.x, b.x), y = min(a.y, b.y), w = abs(b.x - a.x), h = abs(b.y - a.y), fill = if (st.coverAuto) 0xFFF4F4F4.toInt() else st.cover.fill)
    else -> null
}
