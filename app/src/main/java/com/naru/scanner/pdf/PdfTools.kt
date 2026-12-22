package com.naru.scanner.pdf

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.naru.scanner.ocr.Ocr
import com.naru.scanner.ocr.OcrLang
import com.naru.scanner.scan.Filters
import com.naru.scanner.scan.ScanProcessor
import com.naru.scanner.settings.ScanFilter
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min

const val MM = 72f / 25.4f

/** نوع الكارت: بطاقة (85.6×54 مم) أو صفحة بيانات الجواز (125×88 مم). */
enum class IdKind(val wMm: Float, val hMm: Float, val faces: Int, val radiusMm: Float) {
    CARD(85.6f, 53.98f, 2, 3.18f), PASSPORT(125f, 88f, 1, 2f);

    val aspect: Float get() = wMm / hMm
}

/** ترتيب الصور على ورقة A4. الخلايا إما بعدد (cols×rows) أو بمقاس صورة حقيقي بالمللي. */
enum class PhotoGrid(val cols: Int, val rows: Int, val wMm: Float = 0f, val hMm: Float = 0f) {
    ONE(1, 1), TWO(1, 2), FOUR(2, 2), SIX(2, 3), NINE(3, 3),
    P4X6(4, 4, 40f, 60f), P35X45(5, 5, 35f, 45f), P9X13(2, 2, 90f, 130f), P10X15(1, 2, 150f, 100f);

    val count: Int get() = cols * rows
    val sized: Boolean get() = wMm > 0f
}

/** أدوات زيادة: بطاقة على A4، صور على A4، إزالة الظلال، وPDF قابل للبحث. */
object PdfTools {
    private const val A4W = 595.28f
    private const val A4H = 841.89f

    private fun roundRect(cs: PDPageContentStream, x: Float, y: Float, w: Float, h: Float, r: Float) {
        val k = r * 0.4477f
        cs.moveTo(x + r, y)
        cs.lineTo(x + w - r, y)
        cs.curveTo(x + w - k, y, x + w, y + k, x + w, y + r)
        cs.lineTo(x + w, y + h - r)
        cs.curveTo(x + w, y + h - k, x + w - k, y + h, x + w - r, y + h)
        cs.lineTo(x + r, y + h)
        cs.curveTo(x + k, y + h, x, y + h - k, x, y + h - r)
        cs.lineTo(x, y + r)
        cs.curveTo(x, y + k, x + k, y, x + r, y)
        cs.closePath()
    }

    /** مكان كل وش على ورقة A4 (x, y من فوق، w, h) بالـ points. landscape[i] = الصورة عرضية. */
    fun cardSlots(kind: IdKind, scale: Float, landscape: List<Boolean>): List<FloatArray> {
        val gap = 10f * MM
        val sizes = landscape.map { l ->
            val w = kind.wMm * MM * scale
            val h = kind.hMm * MM * scale
            if (l) floatArrayOf(w, h) else floatArrayOf(h, w)
        }
        val total = sizes.sumOf { it[1].toDouble() }.toFloat() + gap * (sizes.size - 1).coerceAtLeast(0)
        // المجموعة في نص الصفحة وأعلى شوية (شكل صور البطاقات المعتاد)
        var y = ((A4H - total) * 0.42f).coerceAtLeast(12f)
        return sizes.map { s -> floatArrayOf((A4W - s[0]) / 2f, y, s[0], s[1]).also { y += s[1] + gap } }
    }

    /** بطاقة: كل وش بمقاسه الحقيقي على ورقة A4 واحدة. */
    fun idCard(ctx: Context, faces: List<File>, out: File, kind: IdKind, scale: Float) {
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            val page = PDPage(PDRectangle(A4W, A4H))
            doc.addPage(page)
            val imgs = faces.map { ImageLoader.toXObject(ctx, doc, Uri.fromFile(it)) }
            val slots = cardSlots(kind, scale, imgs.map { it.width >= it.height })
            PDPageContentStream(doc, page).use { cs ->
                imgs.forEachIndexed { i, img ->
                    val (x, top, w, h) = slots[i]
                    val y = A4H - top - h
                    val r = kind.radiusMm * MM * scale
                    cs.saveGraphicsState()
                    roundRect(cs, x, y, w, h, r)
                    cs.clip()
                    cs.drawImage(img, x, y, w, h)
                    cs.restoreGraphicsState()
                    // خط خفيف حوالين الكارت (بيبان حدوده لو لونه أبيض)
                    cs.setStrokingColor(0.8f, 0.8f, 0.8f)
                    cs.setLineWidth(0.4f)
                    roundRect(cs, x, y, w, h, r)
                    cs.stroke()
                }
            }
            with(PdfOps) { doc.saveTo(out) }
        }
    }

    /** كام صورة على كل ورقة A4. fill = الصورة تملا المكان (بتتقص الأطراف)، غير كده بتظهر كاملة. */
    fun photosOnA4(ctx: Context, uris: List<Uri>, out: File, grid: PhotoGrid, fill: Boolean, repeat: Boolean, progress: Progress) {
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            val list = if (repeat && uris.isNotEmpty()) {
                val pages = (uris.size + grid.count - 1) / grid.count
                List(pages * grid.count) { uris[it % uris.size] }
            } else uris
            val cache = HashMap<Uri, PDImageXObject>()
            val gap = (if (grid.sized) 3f else 6f) * MM
            val margin = 9f * MM
            val cw: Float
            val ch: Float
            if (grid.sized) { cw = grid.wMm * MM; ch = grid.hMm * MM }
            else { cw = (A4W - 2 * margin - gap * (grid.cols - 1)) / grid.cols; ch = (A4H - 2 * margin - gap * (grid.rows - 1)) / grid.rows }
            val left = (A4W - cw * grid.cols - gap * (grid.cols - 1)) / 2f
            val top = if (grid.sized) margin + 4f else margin
            var done = 0
            for (chunk in list.chunked(grid.count)) {
                val page = PDPage(PDRectangle(A4W, A4H))
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    chunk.forEachIndexed { i, uri ->
                        val img = cache.getOrPut(uri) { ImageLoader.toXObject(ctx, doc, uri) }
                        val x = left + (i % grid.cols) * (cw + gap)
                        val y = A4H - top - ch - (i / grid.cols) * (ch + gap)
                        cell(cs, img, x, y, cw, ch, fill || grid.sized, grid.sized && (img.width > img.height) != (cw > ch) && grid != PhotoGrid.P4X6 && grid != PhotoGrid.P35X45)
                        progress(++done, list.size)
                    }
                }
            }
            with(PdfOps) { doc.saveTo(out) }
        }
    }

    private fun cell(cs: PDPageContentStream, img: PDImageXObject, x: Float, y: Float, w: Float, h: Float, fill: Boolean, rotate: Boolean) {
        val iw = (if (rotate) img.height else img.width).toFloat().coerceAtLeast(1f)
        val ih = (if (rotate) img.width else img.height).toFloat().coerceAtLeast(1f)
        val k = if (fill) max(w / iw, h / ih) else min(w / iw, h / ih)
        val dw = iw * k
        val dh = ih * k
        val dx = x + (w - dw) / 2f
        val dy = y + (h - dh) / 2f
        cs.saveGraphicsState()
        cs.addRect(x, y, w, h)
        cs.clip()
        if (rotate) {
            // لفة 90° حوالين مكان الصورة
            cs.transform(Matrix(0f, 1f, -1f, 0f, dx + dw, dy))
            cs.drawImage(img, 0f, 0f, dh, dw)
        } else cs.drawImage(img, dx, dy, dw, dh)
        cs.restoreGraphicsState()
    }

    // ───────────────────────── إزالة الظلال ─────────────────────────

    /** بينضّف صورة كل صفحة ممسوحة (ضل، إضاءة مش متساوية). بيرجع عدد الصفحات اللي اتنضفت. */
    fun removeShadows(src: File, password: String?, out: File, filter: ScanFilter, strength: Float = Filters.NORMAL, progress: Progress): Int {
        var cleaned = 0
        PdfOps.open(src, password).use { doc ->
            val done = IdentityHashMap<COSBase, PDImageXObject>()
            val n = doc.numberOfPages
            for (i in 0 until n) {
                val best = biggest(doc.getPage(i).resources, 0)
                if (best != null) {
                    val (res, name, x) = best
                    val repl = done.getOrPut(x.cosObject) { clean(doc, x, filter, strength) ?: x }
                    if (repl !== x) { res.put(name, repl); cleaned++ }
                }
                progress(i + 1, n)
            }
            if (cleaned > 0) with(PdfOps) { doc.saveTo(out) }
        }
        return cleaned
    }

    /** أول صفحة ممسوحة في الملف (مصغّرة) للمعاينة، أو null لو مفيش. */
    fun scanPreview(src: File, password: String?, maxSide: Int): Bitmap? = PdfOps.open(src, password).use { doc ->
        for (i in 0 until min(doc.numberOfPages, 5)) {
            val page = doc.getPage(i)
            val raw = biggest(page.resources, 0)?.third?.image ?: continue
            val k = maxSide.toFloat() / maxOf(raw.width, raw.height)
            val b = if (k >= 1f) raw else Bitmap.createScaledBitmap(raw, maxOf(1, (raw.width * k).toInt()), maxOf(1, (raw.height * k).toInt()), true)
            if (b !== raw) raw.recycle()
            return@use ScanProcessor.rotate(b, ((page.rotation % 360) + 360) % 360)
        }
        null
    }

    private fun biggest(res: PDResources?, depth: Int): Triple<PDResources, com.tom_roush.pdfbox.cos.COSName, PDImageXObject>? {
        if (res == null || depth > 5) return null
        var best: Triple<PDResources, com.tom_roush.pdfbox.cos.COSName, PDImageXObject>? = null
        for (name in res.xObjectNames.toList()) {
            val x = runCatching { res.getXObject(name) }.getOrNull() ?: continue
            val c = when {
                x is PDImageXObject && !x.isStencil && min(x.width, x.height) >= 600 -> Triple(res, name, x)
                x is PDFormXObject -> biggest(x.resources, depth + 1)
                else -> null
            } ?: continue
            if (best == null || c.third.width.toLong() * c.third.height > best.third.width.toLong() * best.third.height) best = c
        }
        return best
    }

    private fun clean(doc: PDDocument, x: PDImageXObject, filter: ScanFilter, strength: Float): PDImageXObject? {
        val raw = runCatching { x.image }.getOrNull() ?: return null
        val b = ScanProcessor.ensureMutable(raw)
        Filters.apply(b, filter, strength)
        return try { JPEGFactory.createFromImage(doc, b, 0.92f) } finally { b.recycle() }
    }

    // ───────────────────────── PDF قابل للبحث ─────────────────────────

    /** بيقرا الصفحات المصورة ويحط كلامها كطبقة شفافة. بيرجع (عدد الصفحات، عدد الكلمات). */
    suspend fun searchable(ctx: Context, src: File, render: File, password: String?, out: File, lang: OcrLang, progress: Progress): Pair<Int, Int> {
        var pages = 0
        var words = 0
        PdfOps.open(src, password).use { doc ->
            val session = PdfSession.open(render)
            try {
                val font = TextLayer.font(doc) ?: throw IllegalStateException("font")
                val n = doc.numberOfPages
                Ocr.use(ctx, lang) { engine ->
                    for (i in 0 until n) {
                        val have = runCatching { PdfText.page(doc, i).letters }.getOrDefault(0)
                        if (have < 25) {
                            val page = doc.getPage(i)
                            PdfOps.materialize(page)
                            val g = PdfOps.geom(page)
                            val bmp: Bitmap? = session.renderDpi(i, 300, 12_000_000L)
                            if (bmp != null) {
                                val t = engine.read(bmp, g.width, g.height)
                                bmp.recycle()
                                val w = t.lines.map { PdfText.words(it) }.filter { it.isNotEmpty() }
                                if (w.isNotEmpty()) { TextLayer.write(doc, page, font, w); pages++; words += w.sumOf { it.size } }
                            }
                        }
                        progress(i + 1, n)
                    }
                }
                if (pages > 0) with(PdfOps) { doc.saveTo(out) }
            } finally {
                session.closeNow()
            }
        }
        return pages to words
    }
}
