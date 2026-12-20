package com.naru.scanner.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.naru.scanner.R
import com.naru.scanner.pro.Pro
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import kotlin.math.min

/**
 * "Scanned with Naru Scanner" صغيرة تحت كل صفحة في النسخة المجانية (زي CamScanner).
 * الصفحة بتتعلّم عشان العلامة ماتتكررش لو الملف اتعدّل تاني. مستخدمين Pro مفيش علامة.
 */
object Branding {
    const val TEXT = "Scanned with Naru Scanner"
    val KEY: COSName = COSName.getPDFName("NaruBrand")
    private var app: Context? = null
    private var logoCache: Bitmap? = null

    fun init(ctx: Context) { app = ctx.applicationContext }

    val enabled: Boolean get() = !Pro.active

    private fun logo(): Bitmap? {
        logoCache?.let { return it }
        val c = app ?: return null
        val b = runCatching {
            val o = BitmapFactory.Options().apply { inSampleSize = 4 }
            BitmapFactory.decodeResource(c.resources, R.drawable.naru_logo, o)
        }.getOrNull()
        logoCache = b
        return b
    }

    /** بيحط العلامة على الصفحات اللي لسه مافيهاش. */
    fun apply(doc: PDDocument) {
        if (!enabled) return
        var img: PDImageXObject? = null
        val font = PDType1Font.HELVETICA_BOLD
        for (page in doc.pages) {
            if (page.cosObject.getBoolean(KEY, false)) continue
            val lg = logo()
            if (img == null && lg != null) {
                img = runCatching { LosslessFactory.createFromImage(doc, lg) }.getOrNull()
                img?.cosObject?.setBoolean(KEY, true)
            }
            val im = img
            PdfOps.overlay(doc, page) { cs, g ->
                val k = (min(g.width, g.height) / 595f).coerceIn(0.55f, 1.6f)
                val size = 6.8f * k
                val tw = font.getStringWidth(TEXT) / 1000f * size
                val icon = if (im != null) size * 1.5f else 0f
                val padH = 5f * k
                val gap = if (im != null) 3.5f * k else 0f
                val h = size * 2.1f
                val w = padH * 2 + icon + gap + tw
                val m = 8f * k
                val x0 = g.width - m - w
                val y0 = m
                val gs = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.88f }
                cs.saveGraphicsState()
                cs.setGraphicsStateParameters(gs)
                cs.setNonStrokingColor(1f, 1f, 1f)
                val r = h / 2f
                val kk = 0.5523f * r
                cs.moveTo(x0 + r, y0)
                cs.lineTo(x0 + w - r, y0)
                cs.curveTo(x0 + w - r + kk, y0, x0 + w, y0 + r - kk, x0 + w, y0 + r)
                cs.curveTo(x0 + w, y0 + r + kk, x0 + w - r + kk, y0 + h, x0 + w - r, y0 + h)
                cs.lineTo(x0 + r, y0 + h)
                cs.curveTo(x0 + r - kk, y0 + h, x0, y0 + r + kk, x0, y0 + r)
                cs.curveTo(x0, y0 + r - kk, x0 + r - kk, y0, x0 + r, y0)
                cs.closePath()
                cs.fill()
                cs.restoreGraphicsState()
                if (im != null) cs.drawImage(im, x0 + padH, y0 + (h - icon) / 2f, icon, icon)
                cs.beginText()
                cs.setFont(font, size)
                cs.setNonStrokingColor(0.27f, 0.27f, 0.29f)
                cs.newLineAtOffset(x0 + padH + icon + gap, y0 + (h - size * 0.72f) / 2f)
                cs.showText(TEXT)
                cs.endText()
            }
            // الـ stream الأخير هو بتاع العلامة: بنعلّمه عشان Pro يقدر يشيله بعدين
            (page.cosObject.getDictionaryObject(COSName.CONTENTS) as? COSArray)?.let { arr ->
                (arr.getObject(arr.size() - 1) as? COSStream)?.setBoolean(KEY, true)
            }
            page.cosObject.setBoolean(KEY, true)
        }
    }

    /** Pro: بيشيل علامة Naru Scanner من الملفات اللي اتعملت في النسخة المجانية. */
    fun strip(doc: PDDocument) {
        for (page in doc.pages) {
            val d = page.cosObject
            if (!d.getBoolean(KEY, false)) continue
            val arr = d.getDictionaryObject(COSName.CONTENTS) as? COSArray ?: continue
            for (i in arr.size() - 1 downTo 0) {
                val st = arr.getObject(i) as? COSStream ?: continue
                if (st.getBoolean(KEY, false)) arr.remove(i)
            }
            d.removeItem(KEY)
        }
    }

    /** نفس العلامة على صورة (حفظ المسح كصور). */
    fun stamp(src: Bitmap): Bitmap {
        if (!enabled) return src
        val b = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true).also { src.recycle() }
        val c = Canvas(b)
        val k = (min(b.width, b.height) / 1240f).coerceIn(0.4f, 3f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = 19f * k
            color = Color.rgb(69, 69, 74)
        }
        val tw = p.measureText(TEXT)
        val lg = logo()
        val icon = if (lg != null) p.textSize * 1.5f else 0f
        val padH = 14f * k
        val gap = if (lg != null) 10f * k else 0f
        val h = p.textSize * 2.1f
        val w = padH * 2 + icon + gap + tw
        val m = 22f * k
        val rect = RectF(b.width - m - w, b.height - m - h, b.width - m, b.height - m)
        c.drawRoundRect(rect, h / 2, h / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(224, 255, 255, 255) })
        if (lg != null) {
            val top = rect.top + (h - icon) / 2f
            c.drawBitmap(lg, null, RectF(rect.left + padH, top, rect.left + padH + icon, top + icon), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        c.drawText(TEXT, rect.left + padH + icon + gap, rect.centerY() + p.textSize * 0.36f, p)
        return b
    }

}
