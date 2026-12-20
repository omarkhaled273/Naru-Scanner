package com.naru.scanner.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import com.naru.scanner.fonts.FontRegistry
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** تخطيط النص (نفس الحسابات للعرض وللـ PDF). */
object TextLayouts {
    private val cache = LruCache<String, StaticLayout>(64)

    fun pad(it: EItem) = it.size * 0.18f

    private fun paint(it: EItem, px: Float): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = it.color
        textSize = px
        typeface = FontRegistry.typeface(it.font, it.bold, it.italic)
    }

    private fun alignment(a: Int) = when (a) {
        0 -> Layout.Alignment.ALIGN_NORMAL
        2 -> Layout.Alignment.ALIGN_OPPOSITE
        else -> Layout.Alignment.ALIGN_CENTER
    }

    /** layout بحجم خط معيّن (px) وعرض معيّن (px). */
    fun layout(it: EItem, sizePx: Float, widthPx: Int): StaticLayout {
        val key = "${it.text.hashCode()}|${it.text.length}|${it.font}|${it.bold}|${it.italic}|${it.align}|${it.color}|$sizePx|$widthPx"
        cache.get(key)?.let { return it }
        val text = it.text.ifEmpty { " " }
        val l = StaticLayout.Builder.obtain(text, 0, text.length, paint(it, sizePx), widthPx.coerceAtLeast(1))
            .setAlignment(alignment(it.align))
            .setIncludePad(true)
            .build()
        cache.put(key, l)
        return l
    }

    /** ارتفاع المحتوى بالـ points عند عرض الصندوق الحالي. */
    fun contentHeight(it: EItem): Float {
        val k = 4f
        val innerW = ((it.w - 2 * pad(it)) * k).toInt()
        return layout(it, it.size * k, innerW).height / k + 2 * pad(it)
    }

    /** عرض طبيعي (أطول سطر) بالـ points. */
    fun naturalWidth(it: EItem): Float {
        val p = paint(it, it.size * 4f)
        val widest = it.text.ifEmpty { " " }.split('\n').maxOf { p.measureText(it) } / 4f
        return widest + 2 * pad(it) + it.size * 0.3f
    }

    /** حجم الخط الفعلي: لو الصندوق أصغر من الكلام بنصغّر الخط لحد ما يدخل. */
    fun fitSize(e: EItem): Float {
        if (e.autoH) return e.size
        var s = e.size
        val k = 4f
        repeat(14) {
            val p = s * 0.18f
            val l = layout(e, s * k, ((e.w - 2 * p) * k).toInt())
            if (l.height / k + 2 * p <= e.h + 0.5f || s < 3f) return s
            s *= 0.9f
        }
        return s
    }

    /** يرسم النص جوه الصندوق. canvas بوحدة points، و pxPerPt = كام بكسل في الـ point على الشاشة. */
    fun draw(c: Canvas, it: EItem, pxPerPt: Float) {
        val s = fitSize(it)
        val p = s * 0.18f
        val k = pxPerPt.coerceIn(0.5f, 12f)
        val l = layout(it, s * k, ((it.w - 2 * p) * k).toInt())
        val hPt = l.height / k
        c.save()
        c.translate(it.x + p, it.y + (it.h - hPt) / 2f)
        c.scale(1f / k, 1f / k)
        val alpha = (it.opacity * 255).toInt().coerceIn(0, 255)
        if (alpha < 255) c.saveLayerAlpha(0f, 0f, l.width.toFloat(), l.height.toFloat(), alpha)
        l.draw(c)
        if (alpha < 255) c.restore()
        c.restore()
    }
}

/** رسم العناصر على Canvas بوحدة points. */
object Painter {

    /** دمج "ضرب" حقيقي (الكلام تحت الهايلايت يفضل غامق). على الأجهزة القديمة شفافية عادية. */
    fun multiply(p: Paint) {
        if (android.os.Build.VERSION.SDK_INT >= 29) p.blendMode = android.graphics.BlendMode.MULTIPLY
    }

    private fun alphaOf(color: Int, opacity: Float) = (Color.alpha(color) * opacity).toInt().coerceIn(0, 255)

    fun strokePaint(color: Int, width: Float, opacity: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.color = color
        alpha = alphaOf(color, opacity)
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun fillPaint(color: Int, opacity: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
        alpha = alphaOf(color, opacity)
    }

    /** مسار ناعم من نقط (منحنيات بين نصوص المسافات). */
    fun smoothPath(pts: FloatArray, ox: Float, oy: Float, sx: Float, sy: Float): Path {
        val p = Path()
        val n = pts.size / 2
        if (n == 0) return p
        fun X(i: Int) = ox + pts[i * 2] * sx
        fun Y(i: Int) = oy + pts[i * 2 + 1] * sy
        p.moveTo(X(0), Y(0))
        if (n == 1) { p.lineTo(X(0) + 0.01f, Y(0)); return p }
        if (n == 2) { p.lineTo(X(1), Y(1)); return p }
        for (i in 1 until n - 1) {
            val mx = (X(i) + X(i + 1)) / 2f
            val my = (Y(i) + Y(i + 1)) / 2f
            p.quadTo(X(i), Y(i), mx, my)
        }
        p.lineTo(X(n - 1), Y(n - 1))
        return p
    }

    fun arrowHead(x0: Float, y0: Float, x1: Float, y1: Float, stroke: Float): Path {
        val ang = atan2(y1 - y0, x1 - x0)
        val len = max(7f, stroke * 3.6f)
        val spread = 0.45
        val p = Path()
        p.moveTo(x1, y1)
        p.lineTo((x1 - len * cos(ang - spread)).toFloat(), (y1 - len * sin(ang - spread)).toFloat())
        p.lineTo((x1 - len * cos(ang + spread)).toFloat(), (y1 - len * sin(ang + spread)).toFloat())
        p.close()
        return p
    }

    /** يرسم عنصر واحد. الملاحظات بتترسم لوحدها (أيقونة بحجم ثابت على الشاشة). */
    fun draw(c: Canvas, it: EItem, pxPerPt: Float) {
        if (it.type == ItemType.NOTE) return
        c.save()
        if (it.rotatable && it.rot != 0f) c.rotate(it.rot, it.cx, it.cy)
        when (it.type) {
            ItemType.TEXT -> {
                if (Color.alpha(it.fill) > 0) c.drawRect(it.x, it.y, it.x + it.w, it.y + it.h, fillPaint(it.fill, it.opacity))
                TextLayouts.draw(c, it, pxPerPt)
            }
            ItemType.SIGN, ItemType.PEN -> {
                val paint = strokePaint(it.color, it.stroke, if (it.marker) it.opacity * 0.42f else it.opacity)
                if (it.marker) {
                    multiply(paint)
                    paint.strokeCap = Paint.Cap.SQUARE
                }
                for (s in it.strokes) c.drawPath(smoothPath(s, it.x, it.y, it.w, it.h), paint)
            }
            ItemType.SHAPE -> drawShape(c, it)
            ItemType.MARK -> {
                when (it.mark) {
                    MarkKind.HIGHLIGHT -> {
                        val p = fillPaint(it.color, it.opacity * 0.42f)
                        multiply(p)
                        c.drawRect(it.x, it.y, it.x + it.w, it.y + it.h, p)
                    }
                    MarkKind.UNDERLINE -> {
                        val t = max(0.8f, it.h * 0.09f)
                        c.drawRect(it.x, it.y + it.h - t, it.x + it.w, it.y + it.h, fillPaint(it.color, it.opacity))
                    }
                    MarkKind.STRIKE -> {
                        val t = max(0.8f, it.h * 0.08f)
                        val m = it.y + it.h * 0.52f
                        c.drawRect(it.x, m - t / 2, it.x + it.w, m + t / 2, fillPaint(it.color, it.opacity))
                    }
                }
            }
            ItemType.IMAGE -> it.bitmap?.let { b ->
                val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                p.alpha = (it.opacity * 255).toInt().coerceIn(0, 255)
                c.drawBitmap(b, null, RectF(it.x, it.y, it.x + it.w, it.y + it.h), p)
            }
            ItemType.WHITEOUT -> c.drawRect(it.x, it.y, it.x + it.w, it.y + it.h, fillPaint(it.fill, it.opacity))
            ItemType.NOTE -> Unit
        }
        c.restore()
    }

    private fun drawShape(c: Canvas, it: EItem) {
        val sp = strokePaint(it.color, it.stroke, it.opacity)
        val hasFill = Color.alpha(it.fill) > 0
        val fp = fillPaint(it.fill, it.opacity)
        val half = it.stroke / 2f
        val l = it.x + half
        val t = it.y + half
        val r = it.x + it.w - half
        val b = it.y + it.h - half
        when (it.shape) {
            ShapeKind.RECT -> {
                if (hasFill) c.drawRect(l, t, r, b, fp)
                c.drawRect(l, t, r, b, sp.apply { strokeJoin = Paint.Join.MITER; strokeCap = Paint.Cap.SQUARE })
            }
            ShapeKind.ROUND -> {
                val rad = min(abs(it.w), abs(it.h)) * 0.2f
                if (hasFill) c.drawRoundRect(l, t, r, b, rad, rad, fp)
                c.drawRoundRect(l, t, r, b, rad, rad, sp)
            }
            ShapeKind.ELLIPSE -> {
                if (hasFill) c.drawOval(l, t, r, b, fp)
                c.drawOval(l, t, r, b, sp)
            }
            ShapeKind.LINE -> c.drawLine(it.x, it.y, it.x + it.w, it.y + it.h, sp)
            ShapeKind.ARROW -> {
                val x1 = it.x + it.w
                val y1 = it.y + it.h
                val head = arrowHead(it.x, it.y, x1, y1, it.stroke)
                val len = hypot(it.w, it.h).coerceAtLeast(0.01f)
                val back = max(7f, it.stroke * 3.6f) * 0.7f
                c.drawLine(it.x, it.y, x1 - it.w / len * back, y1 - it.h / len * back, sp)
                c.drawPath(head, fillPaint(it.color, it.opacity))
            }
            ShapeKind.CHECK -> {
                val p = Path()
                p.moveTo(it.x + it.w * 0.08f, it.y + it.h * 0.55f)
                p.lineTo(it.x + it.w * 0.38f, it.y + it.h * 0.86f)
                p.lineTo(it.x + it.w * 0.94f, it.y + it.h * 0.14f)
                c.drawPath(p, sp)
            }
            ShapeKind.CROSS -> {
                c.drawLine(it.x + it.w * 0.12f, it.y + it.h * 0.12f, it.x + it.w * 0.88f, it.y + it.h * 0.88f, sp)
                c.drawLine(it.x + it.w * 0.88f, it.y + it.h * 0.12f, it.x + it.w * 0.12f, it.y + it.h * 0.88f, sp)
            }
        }
    }

    /** أيقونة التعليق (فقاعة) في مركز (x,y) بحجم size. */
    fun drawNoteIcon(c: Canvas, x: Float, y: Float, size: Float, color: Int, selected: Boolean) {
        val half = size / 2f
        val body = RectF(x - half, y - half, x + half, y + half * 0.62f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.argb(70, 0, 0, 0) }
        c.drawRoundRect(RectF(body.left, body.top + size * 0.06f, body.right, body.bottom + size * 0.06f), size * 0.22f, size * 0.22f, shadow)
        val tail = Path().apply {
            moveTo(x - half * 0.45f, body.bottom - 1f)
            lineTo(x - half * 0.55f, y + half)
            lineTo(x + half * 0.05f, body.bottom - 1f)
            close()
        }
        c.drawPath(tail, p)
        c.drawRoundRect(body, size * 0.22f, size * 0.22f, p)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = size * 0.08f
            strokeCap = Paint.Cap.ROUND
        }
        val lx0 = body.left + size * 0.22f
        val lx1 = body.right - size * 0.22f
        c.drawLine(lx0, body.top + body.height() * 0.36f, lx1, body.top + body.height() * 0.36f, line)
        c.drawLine(lx0, body.top + body.height() * 0.66f, lx1 - size * 0.18f, body.top + body.height() * 0.66f, line)
        if (selected) {
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = size * 0.08f
            }
            c.drawRoundRect(RectF(body.left - size * 0.12f, body.top - size * 0.12f, body.right + size * 0.12f, body.bottom + size * 0.12f), size * 0.3f, size * 0.3f, ring)
        }
    }

    /** يرسم كل عناصر الصفحة في bitmap (للمعاينات المصغّرة). */
    fun renderPage(base: Bitmap?, page: EPage, items: List<EItem>, widthPx: Int): Bitmap {
        val k = widthPx / page.wPt
        val out = Bitmap.createBitmap(widthPx, ceil(page.hPt * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        if (base != null) c.drawBitmap(base, null, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        c.scale(k, k)
        for (it in items) draw(c, it, k)
        return out
    }
}
