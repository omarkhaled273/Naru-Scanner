package com.naru.scanner.pdf

import android.graphics.Color
import android.text.Layout
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import java.io.File
import kotlin.math.abs
import kotlin.math.min

enum class FieldKind { TEXT, MULTILINE, CHECK, RADIO, CHOICE }

/** خانة في نموذج PDF. rect = مكانها على الصفحة (x, y, w, h بالـ points زي ما بتتعرض). */
class FormField(
    val name: String,
    val label: String,
    val kind: FieldKind,
    val page: Int,
    val rect: FloatArray,
    val options: List<Pair<String, String>>,
    val value: String,
)

class FormInfo(val fields: List<FormField>, val dynamicXfa: Boolean)

/** ملء نماذج الـ PDF (خانات كتابة، علامات صح، اختيارات). */
object PdfForms {
    const val YES = "1"

    private fun pageOf(doc: PDDocument, w: PDAnnotationWidget, index: Map<COSDictionary, Int>): Int {
        w.page?.let { p -> index[p.cosObject]?.let { return it } }
        for (i in 0 until doc.numberOfPages) {
            if (runCatching { doc.getPage(i).annotations.any { it.cosObject === w.cosObject } }.getOrDefault(false)) return i
        }
        return -1
    }

    private fun rectOf(doc: PDDocument, page: Int, w: PDAnnotationWidget): FloatArray? {
        val r = w.rectangle ?: return null
        val g = PdfOps.geom(doc.getPage(page))
        val a = PdfEditor.toDisplay(g, r.lowerLeftX, r.lowerLeftY)
        val b = PdfEditor.toDisplay(g, r.upperRightX, r.upperRightY)
        return floatArrayOf(min(a[0], b[0]), min(a[1], b[1]), abs(a[0] - b[0]), abs(a[1] - b[1]))
    }

    fun read(file: File, password: String? = null): FormInfo = PdfOps.open(file, password).use { doc ->
        val form = doc.documentCatalog.acroForm ?: return@use FormInfo(emptyList(), false)
        val index = HashMap<COSDictionary, Int>()
        for (i in 0 until doc.numberOfPages) index[doc.getPage(i).cosObject] = i
        val out = ArrayList<FormField>()
        for (f in form.fieldTree) {
            if (f.isReadOnly) continue
            val kind = when (f) {
                is PDTextField -> if (f.isMultiline) FieldKind.MULTILINE else FieldKind.TEXT
                is PDCheckBox -> FieldKind.CHECK
                is PDRadioButton -> FieldKind.RADIO
                is PDChoice -> FieldKind.CHOICE
                else -> continue
            }
            val w = f.widgets.firstOrNull { !it.isHidden } ?: continue
            val pi = pageOf(doc, w, index)
            if (pi < 0) continue
            var rect = rectOf(doc, pi, w) ?: continue
            if (f is PDRadioButton) for (o in f.widgets) {
                if (pageOf(doc, o, index) != pi) continue
                val r = rectOf(doc, pi, o) ?: continue
                val x = min(rect[0], r[0]); val y = min(rect[1], r[1])
                rect = floatArrayOf(x, y, maxOf(rect[0] + rect[2], r[0] + r[2]) - x, maxOf(rect[1] + rect[3], r[1] + r[3]) - y)
            }
            val options = when (f) {
                is PDRadioButton -> {
                    val on = f.onValues.toList()
                    val ex = f.exportValues
                    on.mapIndexed { i, v -> v to (ex.getOrNull(i) ?: v) }
                }
                is PDChoice -> f.optionsExportValues.mapIndexed { i, v -> v to (f.optionsDisplayValues.getOrNull(i) ?: v) }
                else -> emptyList()
            }
            val value = runCatching {
                when (f) {
                    is PDCheckBox -> if (f.isChecked) YES else ""
                    is PDRadioButton -> f.value.takeIf { it != "Off" } ?: ""
                    is PDChoice -> f.value.firstOrNull() ?: ""
                    else -> f.valueAsString ?: ""
                }
            }.getOrDefault("")
            val label = (f.alternateFieldName ?: f.partialName ?: "").trim()
            out.add(FormField(f.fullyQualifiedName ?: label, label, kind, pi, rect, options, value))
        }
        FormInfo(out.sortedWith(compareBy({ it.page }, { (it.rect[1] / 8f).toInt() }, { it.rect[0] })), form.xfaIsDynamic())
    }

    private class Drawn(val page: Int, val rect: FloatArray, val text: String, val size: Float, val multi: Boolean)

    /** يملا الخانات ويثبّتها على الصفحة (عشان تبان في أي برنامج وفي الطباعة). */
    fun fill(src: File, password: String?, out: File, values: Map<String, String>) {
        PdfOps.open(src, password).use { doc ->
            val form = doc.documentCatalog.acroForm ?: return
            val index = HashMap<COSDictionary, Int>()
            for (i in 0 until doc.numberOfPages) index[doc.getPage(i).cosObject] = i
            val drawn = ArrayList<Drawn>()
            for (f in form.fieldTree.toList()) {
                val v = values[f.fullyQualifiedName] ?: continue
                when (f) {
                    is PDCheckBox -> runCatching { if (v == YES) f.check() else f.unCheck() }
                    is PDRadioButton -> if (v.isNotEmpty()) runCatching { f.setValue(v) }
                    is PDChoice -> set(doc, f, v, f.optionsDisplayValues.getOrNull(f.optionsExportValues.indexOf(v)) ?: v, index, drawn)
                    is PDTextField -> set(doc, f, v, v, index, drawn)
                    else -> Unit
                }
            }
            form.flatten(form.fieldTree.toList().filter { it.widgets.isNotEmpty() }, false)
            for ((pi, list) in drawn.groupBy { it.page }) PdfOps.overlay(doc, doc.getPage(pi)) { cs, g ->
                for (d in list) {
                    val px = 96f
                    val bmp = TextBitmap.render(d.text, Color.rgb(17, 17, 17), px, align = Layout.Alignment.ALIGN_NORMAL)
                    var k = d.size / px
                    val img = LosslessFactory.createFromImage(doc, bmp)
                    val bw = bmp.width
                    val bh = bmp.height
                    bmp.recycle()
                    if (bw * k > d.rect[2] - 2f) k = (d.rect[2] - 2f).coerceAtLeast(4f) / bw
                    val w = bw * k
                    val h = bh * k
                    val rtl = d.text.any { PdfText.isRtl(it) }
                    val x = if (rtl) d.rect[0] + d.rect[2] - w - 1f else d.rect[0] + 1f
                    val y = if (d.multi) d.rect[1] + 1f else d.rect[1] + (d.rect[3] - h) / 2f
                    cs.drawImage(img, x, g.height - y - h, w, h)
                }
            }
            with(PdfOps) { doc.saveTo(out) }
        }
    }

    /**
     * النص الإنجليزي بيتكتب بخط الخانة نفسه. العربي (أو أي حرف مش موجود في خط الخانة)
     * بيترسم بخط الموبايل متشكّل صح.
     */
    private fun set(doc: PDDocument, f: PDField, value: String, shown: String, index: Map<COSDictionary, Int>, drawn: MutableList<Drawn>) {
        val plain = shown.none { it.code > 0xFF }
        if (plain && runCatching { f.setValue(value) }.isSuccess) return
        runCatching { f.setValue("") }
        if (shown.isBlank()) return
        for (w in f.widgets) {
            w.cosObject.removeItem(com.tom_roush.pdfbox.cos.COSName.AP)
            val pi = pageOf(doc, w, index)
            if (pi < 0) continue
            val r = rectOf(doc, pi, w) ?: continue
            val multi = f is PDTextField && f.isMultiline
            val da = Regex("([0-9.]+)\\s+Tf").find(f.cosObject.getString(com.tom_roush.pdfbox.cos.COSName.DA) ?: "")?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
            val size = if (da > 3f) da else if (multi) 11f else (r[3] * 0.62f).coerceIn(6f, 13f)
            drawn.add(Drawn(pi, r, shown, size, multi))
        }
    }
}
