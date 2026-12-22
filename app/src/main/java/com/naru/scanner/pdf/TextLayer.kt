package com.naru.scanner.pdf

import android.content.Context
import com.naru.scanner.R
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix

/** طبقة نص شفافة فوق الصفحة المصورة: بتخلي البحث والنسخ يشتغلوا من غير ما الشكل يتغيّر. */
object TextLayer {
    private var app: Context? = null

    fun init(ctx: Context) { app = ctx.applicationContext }

    /** خط فيه عربي ولاتيني (الجزء المستخدم منه بس هو اللي بيتحط في الملف). */
    fun font(doc: PDDocument): PDFont? = runCatching {
        app!!.resources.openRawResource(R.font.plex_regular).use { PDType0Font.load(doc, it, true) }
    }.getOrNull()

    private val marks = Regex("\\p{Mn}+")

    /** الكلمة بترتيب الرسم (شمال ليمين)، زي ما برامج الـ PDF بتخزن العربي. */
    fun visual(word: String): String {
        val w = marks.replace(word, "")
        if (w.none { PdfText.isRtl(it) }) return w
        val runs = ArrayList<StringBuilder>()
        val kinds = ArrayList<Boolean>()
        for (c in w) {
            // الأرقام والحروف اللاتيني جوه الكلمة بتفضل بترتيبها
            val r = !(c in '0'..'9' || c in '٠'..'٩' || (c.isLetter() && !PdfText.isRtl(c)) || (c in ".,/:-" && kinds.lastOrNull() == false))
            if (kinds.lastOrNull() != r) { runs.add(StringBuilder()); kinds.add(r) }
            runs.last().append(c)
        }
        return buildString {
            for (i in runs.indices.reversed()) {
                if (!kinds[i]) append(runs[i]) else for (c in runs[i].reversed()) append(
                    when (c) { '(' -> ')'; ')' -> '('; '[' -> ']'; ']' -> '['; '«' -> '»'; '»' -> '«'; else -> c },
                )
            }
        }
    }

    private fun PDFont.can(c: Char): Boolean = runCatching { encode(c.toString()); true }.getOrDefault(false)

    fun write(doc: PDDocument, page: PDPage, font: PDFont, words: List<TextWord>) {
        if (words.isEmpty()) return
        val ok = HashMap<Char, Boolean>()
        PdfOps.overlay(doc, page) { cs, g ->
            cs.setRenderingMode(RenderingMode.NEITHER)
            for (w in words) {
                val s = visual(w.text).filter { c -> ok.getOrPut(c) { font.can(c) } }
                if (s.isBlank() || w.w <= 0f || w.h <= 0f) continue
                val size = (w.h * 0.8f).coerceIn(2f, 200f)
                val tw = font.getStringWidth(s) / 1000f * size
                if (tw <= 0f) continue
                cs.beginText()
                cs.setFont(font, size)
                cs.setHorizontalScaling((100f * w.w / tw).coerceIn(5f, 900f))
                cs.setTextMatrix(Matrix(1f, 0f, 0f, 1f, w.x, g.height - w.y - w.h * 0.8f))
                cs.showText(s)
                cs.endText()
            }
        }
    }
}
