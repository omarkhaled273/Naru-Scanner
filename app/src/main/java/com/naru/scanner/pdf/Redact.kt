package com.naru.scanner.pdf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDNonTerminalField
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * إخفاء نهائي: الصفحة اللي عليها مربعات إخفاء بتتحول لصورة والمربعات مرسومة فيها،
 * فالكلام اللي تحت مش بيفضل موجود في الملف (لا بالنسخ ولا بالبحث ولا بأي برنامج).
 * باقي كلام الصفحة بيرجع كطبقة شفافة عشان البحث والنسخ يفضلوا شغالين.
 */
object Redact {
    private const val DPI = 220

    /** منطقة إخفاء: 4 أركان بالـ points على الصفحة زي ما بتتعرض. */
    class Area(val pts: List<FloatArray>, val color: Int) {
        val l get() = pts.minOf { it[0] }
        val t get() = pts.minOf { it[1] }
        val r get() = pts.maxOf { it[0] }
        val b get() = pts.maxOf { it[1] }

        fun touches(x: Float, y: Float, w: Float, h: Float, pad: Float = 1.5f): Boolean =
            x < r + pad && x + w > l - pad && y < b + pad && y + h > t - pad
    }

    /** نقطة على صفحة مقاسها w×h بعد لفّها rot درجة مع عقارب الساعة. */
    fun turn(p: FloatArray, rot: Int, w: Float, h: Float): FloatArray = when (PdfOps.norm(rot)) {
        90 -> floatArrayOf(h - p[1], p[0])
        180 -> floatArrayOf(w - p[0], h - p[1])
        270 -> floatArrayOf(p[1], w - p[0])
        else -> p
    }

    fun burn(src: File, out: File, areas: Map<Int, List<Area>>) {
        PdfOps.open(src, null).use { doc ->
            val session = runBlocking { PdfSession.open(src) }
            try {
                val font = lazy { TextLayer.font(doc) }
                val hit = HashSet<COSBase>()
                for ((i, list) in areas) {
                    if (i !in 0 until doc.numberOfPages || list.isEmpty()) continue
                    val page = doc.getPage(i)
                    PdfOps.materialize(page)
                    burnPage(doc, page, i, session, list, font, hit)
                }
                dropFields(doc, hit)
                // نسخ تانية من الكلام ممكن تكون متخزنة برّه الصفحات
                val cat = doc.documentCatalog.cosObject
                for (k in listOf("StructTreeRoot", "MarkInfo", "PieceInfo", "Metadata")) cat.removeItem(COSName.getPDFName(k))
                with(PdfOps) { doc.saveTo(out) }
            } finally {
                runBlocking { session.closeNow() }
            }
        }
    }

    private fun burnPage(doc: PDDocument, page: PDPage, index: Int, session: PdfSession, list: List<Area>, font: Lazy<com.tom_roush.pdfbox.pdmodel.font.PDFont?>, hit: HashSet<COSBase>) {
        val g = PdfOps.geom(page)
        val words = runCatching { PdfText.page(doc, index) }.getOrNull()?.lines.orEmpty()
            .map { l -> PdfText.words(l).filter { w -> list.none { it.touches(w.x, w.y, w.w, w.h) } } }
            .filter { it.isNotEmpty() }
        val bmp = runBlocking { session.renderDpi(index, DPI, 16_000_000L) } ?: throw OutOfMemoryError()
        val c = Canvas(bmp)
        val kx = bmp.width / g.width
        val ky = bmp.height / g.height
        val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        for (a in list) {
            paint.color = a.color or (0xFF shl 24)
            val path = Path()
            a.pts.forEachIndexed { k, p -> if (k == 0) path.moveTo(p[0] * kx, p[1] * ky) else path.lineTo(p[0] * kx, p[1] * ky) }
            path.close()
            c.drawPath(path, paint)
        }
        val img = JPEGFactory.createFromImage(doc, bmp, 0.9f)
        bmp.recycle()

        // التعليقات واللينكات اللي برّه المناطق بتفضل. أي حاجة تانية (خانات نماذج، أختام..) بقت جزء من الصورة
        val keep = page.annotations.filter { a ->
            val r = a.rectangle
            val ok = (a is PDAnnotationText || a is PDAnnotationLink) && r != null
            if (!ok) { hit.add(a.cosObject); return@filter false }
            val p1 = PdfEditor.toDisplay(g, r.lowerLeftX, r.lowerLeftY)
            val p2 = PdfEditor.toDisplay(g, r.upperRightX, r.upperRightY)
            val x = minOf(p1[0], p2[0]); val y = minOf(p1[1], p2[1])
            list.none { it.touches(x, y, kotlin.math.abs(p1[0] - p2[0]), kotlin.math.abs(p1[1] - p2[1])) }
        }
        val d = page.cosObject
        for (k in listOf("Contents", "Thumb", "PieceInfo", "Metadata", "StructParents", "B", "AA")) d.removeItem(COSName.getPDFName(k))
        // علامة النسخة المجانية كانت جزء من المحتوى القديم وبقت في الصورة
        page.resources = PDResources()
        page.mediaBox = page.cropBox
        page.annotations = keep
        PdfOps.overlay(doc, page) { cs, gg -> cs.drawImage(img, 0f, 0f, gg.width, gg.height) }
        font.value?.let { TextLayer.write(doc, page, it, words) }
    }

    /** خانات النماذج اللي كانت على صفحة اتخفت: قيمتها بتتشال من الملف. */
    private fun dropFields(doc: PDDocument, hit: Set<COSBase>) {
        if (hit.isEmpty()) return
        runCatching {
            val form = doc.documentCatalog.acroForm ?: return
            fun touched(f: PDField): Boolean =
                f.widgets.any { it.cosObject in hit } || (f is PDNonTerminalField && f.children.any { touched(it) })
            form.fields = form.fields.filter { !touched(it) }
        }
    }
}
