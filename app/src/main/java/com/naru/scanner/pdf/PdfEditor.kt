package com.naru.scanner.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.naru.scanner.ui.editor.EDoc
import com.naru.scanner.ui.editor.EItem
import com.naru.scanner.ui.editor.ItemType
import com.naru.scanner.ui.editor.MarkKind
import com.naru.scanner.ui.editor.ShapeKind
import com.naru.scanner.ui.editor.TextLayouts
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** تعليق (ملاحظة لاصقة) جوه ملف PDF. المكان بالـ points على الصفحة زي ما بتتعرض. */
class NoteInfo(
    val page: Int,
    val index: Int,
    val x: Float,
    val y: Float,
    val text: String,
    val author: String,
    val date: Long,
    val color: Int,
)

/** تطبيق تعديلات المحرر على الملف (رسم فيكتور واضح في أي زوم) + التعليقات كتعليقات PDF حقيقية. */
object PdfEditor {

    private const val NOTE = 22f
    private val POPUP: COSName = COSName.getPDFName("Popup")

    fun apply(src: File, out: File, doc: EDoc) {
        // "إخفاء نهائي": الأول باقي التعديلات، وبعدين المحتوى اللي تحت المربعات بيتشال من الملف نفسه
        val secure = doc.items.filter { it.type == ItemType.WHITEOUT && it.secure }
        if (secure.isNotEmpty()) {
            val tmp = File(out.parentFile, out.name + "." + System.nanoTime() + ".edit")
            try {
                write(src, tmp, doc.copy(items = doc.items.filter { it !in secure }), brand = false)
                val areas = HashMap<Int, List<Redact.Area>>()
                doc.pages.forEachIndexed { i, p ->
                    val list = secure.filter { it.page == p.key }
                    if (list.isNotEmpty()) areas[i] = list.map { Redact.Area(it.corners().map { c -> Redact.turn(c, p.rot, p.wPt, p.hPt) }, it.fill) }
                }
                Redact.burn(tmp, out, areas)
            } finally {
                tmp.delete()
            }
        } else write(src, out, doc, brand = true)
    }

    private fun write(src: File, out: File, doc: EDoc, brand: Boolean) {
        PdfOps.open(src, null).use { pd ->
            val orig = (0 until pd.numberOfPages).map { pd.getPage(it) }
            orig.forEach { PdfOps.materialize(it) }
            // التعليقات القديمة اتقرت في المحرر كعناصر، فبنشيلها ونكتبها من جديد
            orig.forEach { removeNotes(it) }
            val used = HashSet<Int>()
            val built = ArrayList<PDPage>()
            for (p in doc.pages) {
                val page = when {
                    p.src !in orig.indices -> PDPage(PDRectangle(p.wPt, p.hPt))
                    used.add(p.src) -> orig[p.src]
                    else -> PDPage(COSDictionary(orig[p.src].cosObject)).also { it.annotations = emptyList() }
                }
                val items = doc.itemsOn(p.key)
                if (items.isNotEmpty()) drawItems(pd, page, items, p.wPt, p.hPt)
                page.rotation = PdfOps.norm(page.rotation + p.rot)
                built.add(page)
            }
            val tree = pd.pages
            val root = tree.cosObject
            root.setItem(COSName.KIDS, COSArray())
            root.setInt(COSName.COUNT, 0)
            built.forEach { tree.add(it) }
            if (!brand) Branding.strip(pd)
            with(PdfOps) { pd.saveTo(out, brand) }
        }
    }

    private fun drawItems(pd: PDDocument, page: PDPage, items: List<EItem>, wPt: Float, hPt: Float) {
        val g = PdfOps.geom(page)
        val sx = g.width / wPt.coerceAtLeast(1f)
        val sy = g.height / hPt.coerceAtLeast(1f)
        val flat = items.filter { it.type != ItemType.NOTE }
        if (flat.isNotEmpty()) {
            PDPageContentStream(pd, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                cs.transform(g.matrix)
                // من هنا: إحداثيات العرض بالـ points و y لتحت (زي المحرر بالظبط)
                cs.transform(Matrix(sx, 0f, 0f, -sy, 0f, g.height))
                for (it in flat) {
                    cs.saveGraphicsState()
                    try { drawItem(pd, cs, it) } finally { cs.restoreGraphicsState() }
                }
            }
        }
        // التعليقات + تعليقات التظليل
        val notes = ArrayList<PDAnnotation>()
        for (it in items) {
            if (it.type == ItemType.NOTE) notes.add(note(pd, g, it.x * sx, it.y * sy, it.comment, it.author, it.color, it.date))
            if (it.type == ItemType.MARK && it.comment.isNotBlank()) {
                val c = it.corners()
                val ex = max(c[1][0], c[2][0]) + 8f
                val ey = min(c[1][1], c[0][1]) + it.h / 2f
                notes.add(note(pd, g, ex * sx, ey * sy, it.comment, it.author, it.color, it.date))
            }
        }
        if (notes.isNotEmpty()) page.annotations = page.annotations + notes
    }

    private fun rgb(c: Int) = floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f)

    private fun alpha(cs: PDPageContentStream, a: Float, multiply: Boolean = false) {
        if (a >= 0.999f && !multiply) return
        val gs = PDExtendedGraphicsState()
        gs.strokingAlphaConstant = a.coerceIn(0f, 1f)
        gs.nonStrokingAlphaConstant = a.coerceIn(0f, 1f)
        if (multiply) gs.blendMode = BlendMode.MULTIPLY
        cs.setGraphicsStateParameters(gs)
    }

    private fun stroke(cs: PDPageContentStream, color: Int, width: Float) {
        val c = rgb(color)
        cs.setStrokingColor(c[0], c[1], c[2])
        cs.setLineWidth(width)
        cs.setLineCapStyle(1)
        cs.setLineJoinStyle(1)
    }

    private fun fill(cs: PDPageContentStream, color: Int) {
        val c = rgb(color)
        cs.setNonStrokingColor(c[0], c[1], c[2])
    }

    private fun ellipse(cs: PDPageContentStream, l: Float, t: Float, r: Float, b: Float) {
        val k = 0.5523f
        val cx = (l + r) / 2; val cy = (t + b) / 2
        val rx = (r - l) / 2; val ry = (b - t) / 2
        cs.moveTo(cx + rx, cy)
        cs.curveTo(cx + rx, cy + ry * k, cx + rx * k, cy + ry, cx, cy + ry)
        cs.curveTo(cx - rx * k, cy + ry, cx - rx, cy + ry * k, cx - rx, cy)
        cs.curveTo(cx - rx, cy - ry * k, cx - rx * k, cy - ry, cx, cy - ry)
        cs.curveTo(cx + rx * k, cy - ry, cx + rx, cy - ry * k, cx + rx, cy)
        cs.closePath()
    }

    private fun roundRect(cs: PDPageContentStream, l: Float, t: Float, r: Float, b: Float, rad0: Float) {
        val rad = min(rad0, min((r - l) / 2, (b - t) / 2))
        val k = 0.5523f * rad
        cs.moveTo(l + rad, t)
        cs.lineTo(r - rad, t)
        cs.curveTo(r - rad + k, t, r, t + rad - k, r, t + rad)
        cs.lineTo(r, b - rad)
        cs.curveTo(r, b - rad + k, r - rad + k, b, r - rad, b)
        cs.lineTo(l + rad, b)
        cs.curveTo(l + rad - k, b, l, b - rad + k, l, b - rad)
        cs.lineTo(l, t + rad)
        cs.curveTo(l, t + rad - k, l + rad - k, t, l + rad, t)
        cs.closePath()
    }

    /** مسار ناعم (نفس اللي بيترسم على الشاشة). */
    private fun smooth(cs: PDPageContentStream, pts: FloatArray, ox: Float, oy: Float, sx: Float, sy: Float) {
        val n = pts.size / 2
        if (n == 0) return
        fun X(i: Int) = ox + pts[i * 2] * sx
        fun Y(i: Int) = oy + pts[i * 2 + 1] * sy
        cs.moveTo(X(0), Y(0))
        if (n == 1) { cs.lineTo(X(0) + 0.01f, Y(0)); return }
        if (n == 2) { cs.lineTo(X(1), Y(1)); return }
        var px = X(0); var py = Y(0)
        for (i in 1 until n - 1) {
            val mx = (X(i) + X(i + 1)) / 2f
            val my = (Y(i) + Y(i + 1)) / 2f
            // تحويل منحنى تربيعي لمكعب
            val c1x = px + 2f / 3f * (X(i) - px); val c1y = py + 2f / 3f * (Y(i) - py)
            val c2x = mx + 2f / 3f * (X(i) - mx); val c2y = my + 2f / 3f * (Y(i) - my)
            cs.curveTo(c1x, c1y, c2x, c2y, mx, my)
            px = mx; py = my
        }
        cs.lineTo(X(n - 1), Y(n - 1))
    }

    private fun drawItem(pd: PDDocument, cs: PDPageContentStream, it: EItem) {
        if (it.rotatable && it.rot != 0f) {
            cs.transform(Matrix.getTranslateInstance(it.cx, it.cy))
            cs.transform(Matrix.getRotateInstance(Math.toRadians(it.rot.toDouble()), 0f, 0f))
            cs.transform(Matrix.getTranslateInstance(-it.cx, -it.cy))
        }
        when (it.type) {
            ItemType.TEXT -> {
                if (Color.alpha(it.fill) > 0) {
                    alpha(cs, it.opacity * Color.alpha(it.fill) / 255f)
                    fill(cs, it.fill)
                    cs.addRect(it.x, it.y, it.w, it.h)
                    cs.fill()
                }
                val bmp = textBitmap(it)
                val img = LosslessFactory.createFromImage(pd, bmp)
                bmp.recycle()
                // الصورة بتترسم معكوسة رأسياً عشان المحاور فوق لتحت
                cs.drawImage(img, it.x, it.y + it.h, it.w, -it.h)
            }
            ItemType.SIGN, ItemType.PEN -> {
                alpha(cs, if (it.marker) it.opacity * 0.42f else it.opacity, multiply = it.marker)
                stroke(cs, it.color, it.stroke)
                if (it.marker) cs.setLineCapStyle(2)
                for (s in it.strokes) { smooth(cs, s, it.x, it.y, it.w, it.h); cs.stroke() }
            }
            ItemType.SHAPE -> shape(cs, it)
            ItemType.MARK -> when (it.mark) {
                MarkKind.HIGHLIGHT -> {
                    alpha(cs, it.opacity * 0.42f, multiply = true)
                    fill(cs, it.color)
                    cs.addRect(it.x, it.y, it.w, it.h)
                    cs.fill()
                }
                MarkKind.UNDERLINE -> {
                    alpha(cs, it.opacity)
                    fill(cs, it.color)
                    val t = max(0.8f, it.h * 0.09f)
                    cs.addRect(it.x, it.y + it.h - t, it.w, t)
                    cs.fill()
                }
                MarkKind.STRIKE -> {
                    alpha(cs, it.opacity)
                    fill(cs, it.color)
                    val t = max(0.8f, it.h * 0.08f)
                    cs.addRect(it.x, it.y + it.h * 0.52f - t / 2, it.w, t)
                    cs.fill()
                }
            }
            ItemType.IMAGE -> it.bitmap?.let { b ->
                alpha(cs, it.opacity)
                val img = if (b.hasAlpha()) LosslessFactory.createFromImage(pd, b) else JPEGFactory.createFromImage(pd, b, 0.94f)
                cs.drawImage(img, it.x, it.y + it.h, it.w, -it.h)
            }
            ItemType.WHITEOUT -> {
                alpha(cs, it.opacity)
                fill(cs, it.fill)
                cs.addRect(it.x, it.y, it.w, it.h)
                cs.fill()
            }
            ItemType.NOTE -> Unit
        }
    }

    private fun shape(cs: PDPageContentStream, it: EItem) {
        val hasFill = Color.alpha(it.fill) > 0
        // شفافية الخط غير شفافية التعبئة
        val fa = if (hasFill) it.opacity * Color.alpha(it.fill) / 255f else it.opacity
        if (it.opacity < 0.999f || fa < 0.999f) {
            val gs = PDExtendedGraphicsState()
            gs.strokingAlphaConstant = it.opacity.coerceIn(0f, 1f)
            gs.nonStrokingAlphaConstant = (if (it.shape == ShapeKind.ARROW) it.opacity else fa).coerceIn(0f, 1f)
            cs.setGraphicsStateParameters(gs)
        }
        stroke(cs, it.color, it.stroke)
        if (hasFill) fill(cs, it.fill)
        val half = it.stroke / 2f
        val l = it.x + half; val t = it.y + half
        val r = it.x + it.w - half; val b = it.y + it.h - half
        fun finish() = if (hasFill) cs.fillAndStroke() else cs.stroke()
        when (it.shape) {
            ShapeKind.RECT -> { cs.setLineJoinStyle(0); cs.addRect(l, t, r - l, b - t); finish() }
            ShapeKind.ROUND -> { roundRect(cs, l, t, r, b, min(abs(it.w), abs(it.h)) * 0.2f); finish() }
            ShapeKind.ELLIPSE -> { ellipse(cs, l, t, r, b); finish() }
            ShapeKind.LINE -> { cs.moveTo(it.x, it.y); cs.lineTo(it.x + it.w, it.y + it.h); cs.stroke() }
            ShapeKind.ARROW -> {
                val x1 = it.x + it.w; val y1 = it.y + it.h
                val len = hypot(it.w, it.h).coerceAtLeast(0.01f)
                val head = max(7f, it.stroke * 3.6f)
                cs.moveTo(it.x, it.y)
                cs.lineTo(x1 - it.w / len * head * 0.7f, y1 - it.h / len * head * 0.7f)
                cs.stroke()
                val ang = atan2(it.h, it.w).toDouble()
                fill(cs, it.color)
                cs.moveTo(x1, y1)
                cs.lineTo((x1 - head * cos(ang - 0.45)).toFloat(), (y1 - head * sin(ang - 0.45)).toFloat())
                cs.lineTo((x1 - head * cos(ang + 0.45)).toFloat(), (y1 - head * sin(ang + 0.45)).toFloat())
                cs.closePath()
                cs.fill()
            }
            ShapeKind.CHECK -> {
                cs.moveTo(it.x + it.w * 0.08f, it.y + it.h * 0.55f)
                cs.lineTo(it.x + it.w * 0.38f, it.y + it.h * 0.86f)
                cs.lineTo(it.x + it.w * 0.94f, it.y + it.h * 0.14f)
                cs.stroke()
            }
            ShapeKind.CROSS -> {
                cs.moveTo(it.x + it.w * 0.12f, it.y + it.h * 0.12f); cs.lineTo(it.x + it.w * 0.88f, it.y + it.h * 0.88f)
                cs.moveTo(it.x + it.w * 0.88f, it.y + it.h * 0.12f); cs.lineTo(it.x + it.w * 0.12f, it.y + it.h * 0.88f)
                cs.stroke()
            }
        }
    }

    /** النص كصورة شفافة بدقة ~300 DPI (العربي بيتشكل صح بأي خط). */
    private fun textBitmap(it: EItem): Bitmap {
        val k = (300f / 72f).coerceAtMost(3200f / max(it.w, it.h).coerceAtLeast(1f))
        val w = (it.w * k).roundToInt().coerceAtLeast(1)
        val h = (it.h * k).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(k, k)
        c.translate(-it.x, -it.y)
        TextLayouts.draw(c, it, k)
        return bmp
    }

    private fun note(pd: PDDocument, g: PageGeom, x: Float, y: Float, text: String, author: String, color: Int, date: Long): PDAnnotationText {
        // من إحداثيات العرض (y لتحت) لإحداثيات الـ PDF
        val p = g.matrix.transformPoint(x, g.height - y)
        val a = PDAnnotationText()
        a.rectangle = PDRectangle(p.x - NOTE / 2, p.y - NOTE / 2, NOTE, NOTE)
        a.contents = text
        a.titlePopup = author.ifBlank { "Naru Scanner" }
        a.color = PDColor(rgb(color), PDDeviceRGB.INSTANCE)
        a.name = PDAnnotationText.NAME_COMMENT
        a.isPrinted = true
        a.isNoZoom = true
        a.isNoRotate = true
        val cal = Calendar.getInstance().apply { if (date > 0) timeInMillis = date }
        a.setModifiedDate(cal)
        a.creationDate = cal
        runCatching { a.constructAppearances(pd) }
        return a
    }

    private fun isNote(a: COSBase?): Boolean {
        val d = (if (a is COSObject) a.getObject() else a) as? COSDictionary ?: return false
        return d.getNameAsString(COSName.SUBTYPE) == PDAnnotationText.SUB_TYPE
    }

    /** بيشيل التعليقات (Text) والـ popup بتاعها من الصفحة. */
    private fun removeNotes(page: PDPage) {
        val arr = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: return
        val drop = HashSet<COSDictionary>()
        for (i in 0 until arr.size()) {
            val d = arr.getObject(i) as? COSDictionary ?: continue
            if (d.getNameAsString(COSName.SUBTYPE) == PDAnnotationText.SUB_TYPE) {
                drop.add(d)
                (d.getDictionaryObject(POPUP) as? COSDictionary)?.let { drop.add(it) }
            }
        }
        if (drop.isEmpty()) return
        val keep = COSArray()
        for (i in 0 until arr.size()) {
            val d = arr.getObject(i) as? COSDictionary
            if (d != null && d in drop) continue
            keep.add(arr.get(i))
        }
        page.cosObject.setItem(COSName.ANNOTS, keep)
    }

    // ───────────────────────── قراءة/تعديل التعليقات ─────────────────────────

    internal fun toDisplay(g: PageGeom, px: Float, py: Float): FloatArray {
        val m = g.matrix
        val a = m.scaleX; val b = m.shearY; val c = m.shearX; val d = m.scaleY
        val e = m.translateX; val f = m.translateY
        val det = a * d - b * c
        val x = (d * (px - e) - c * (py - f)) / det
        val y = (-b * (px - e) + a * (py - f)) / det
        return floatArrayOf(x, g.height - y)
    }

    private fun parseDate(s: String?): Long {
        if (s.isNullOrBlank()) return 0L
        return runCatching { com.tom_roush.pdfbox.util.DateConverter.toCalendar(s)?.timeInMillis ?: 0L }.getOrDefault(0L)
    }

    fun readNotes(file: File): List<NoteInfo> = runCatching {
        PdfOps.open(file, null).use { pd ->
            val out = ArrayList<NoteInfo>()
            for (pi in 0 until pd.numberOfPages) {
                val page = pd.getPage(pi)
                val g = PdfOps.geom(page)
                var idx = 0
                for (a in page.annotations) {
                    if (a !is PDAnnotationText) continue
                    val r = a.rectangle ?: continue
                    val p = toDisplay(g, r.lowerLeftX + r.width / 2, r.lowerLeftY + r.height / 2)
                    val col = a.color?.let { c ->
                        val v = runCatching { c.toRGB() }.getOrNull()
                        if (v != null) (0xFF shl 24) or v else null
                    } ?: 0xFFF2A900.toInt()
                    out.add(NoteInfo(pi, idx, p[0], p[1], a.contents ?: "", a.titlePopup ?: "", parseDate(a.modifiedDate), col))
                    idx++
                }
            }
            out
        }
    }.getOrDefault(emptyList())

    /** text = null → حذف التعليق. */
    fun editNote(src: File, out: File, page: Int, index: Int, text: String?) {
        PdfOps.open(src, null).use { pd ->
            val p = pd.getPage(page)
            val list = p.annotations.toMutableList()
            val notes = list.filterIsInstance<PDAnnotationText>()
            val target = notes.getOrNull(index) ?: return
            if (text == null) {
                val popup = target.cosObject.getDictionaryObject(POPUP)
                list.removeAll { it === target || (popup != null && it.cosObject === popup) }
            } else {
                target.contents = text
                target.setModifiedDate(Calendar.getInstance())
                runCatching { target.constructAppearances(pd) }
            }
            p.annotations = list
            with(PdfOps) { pd.saveTo(out) }
        }
    }
}
