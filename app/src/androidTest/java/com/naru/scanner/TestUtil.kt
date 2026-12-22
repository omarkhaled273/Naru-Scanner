package com.naru.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.naru.scanner.pdf.PdfText
import com.naru.scanner.pdf.TextLayer
import com.naru.scanner.util.MediaSaver
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import java.io.File

object TestUtil {
    const val TAG = "NaruTest"

    fun log(msg: String) {
        Log.i(TAG, msg)
    }

    /** صفحة شبه مستند حقيقي: عنوان + سطور + صورة. */
    fun page(title: String, accent: Int, w: Int = 1240, h: Int = 1754, n: Int = 1): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = accent
        c.drawRect(0f, 0f, w.toFloat(), h * 0.09f, p)
        p.color = Color.WHITE
        p.textSize = h * 0.035f
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        c.drawText("$title — $n", w / 2f, h * 0.06f, p)
        p.color = Color.rgb(90, 90, 90)
        for (i in 0 until 22) {
            val y = h * 0.14f + i * h * 0.026f
            val len = if (i % 5 == 4) 0.55f else 0.86f
            c.drawRect(w * 0.07f, y, w * (0.07f + len), y + h * 0.007f, p)
        }
        val top = h * 0.74f
        p.shader = LinearGradient(0f, top, w.toFloat(), h * 0.95f, accent, Color.rgb(255, 210, 120), Shader.TileMode.CLAMP)
        c.drawRect(w * 0.07f, top, w * 0.93f, h * 0.95f, p)
        p.shader = null
        p.color = Color.WHITE
        c.drawCircle(w * 0.3f, h * 0.84f, h * 0.05f, p)
        return b
    }

    /**
     * صورة "مصوّرة" واقعية: ورقة على مكتب خشب بمنظور مايل وضل.
     * corners = TL,TR,BR,BL نسبي (8 أرقام).
     */
    fun scenePhoto(page: Bitmap, w: Int, h: Int, corners: FloatArray, shadow: Boolean = true, clutter: Boolean = false): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(112, 72, 42), Color.rgb(158, 108, 66), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        for (i in 0 until 80) {
            p.color = Color.argb(28 + (i * 37) % 30, 50, 25, 8)
            val y = i * h / 80f + (i * 13) % 9
            c.drawRect(0f, y, w.toFloat(), y + 3f + (i % 4), p)
        }
        if (clutter) {
            // أرضية فاتحة بيج تحت-شمال + ورق أبيض تاني لازق في ركن الصفحة (زي صورة العقد)
            p.color = Color.rgb(197, 172, 142)
            c.drawRect(0f, h * 0.55f, w * 0.10f, h.toFloat(), p)
            val x0 = corners[0] * w
            val y0 = corners[1] * h
            val other = android.graphics.Path().apply {
                moveTo(x0 - w * 0.30f, y0 - h * 0.10f)
                lineTo(x0 + w * 0.05f, y0 - h * 0.16f)
                lineTo(x0 + w * 0.10f, y0 + h * 0.05f)
                lineTo(x0 - w * 0.25f, y0 + h * 0.12f)
                close()
            }
            p.color = Color.rgb(243, 243, 243)
            c.drawPath(other, p)
        }
        val m = android.graphics.Matrix()
        val dst = FloatArray(8) { if (it % 2 == 0) corners[it] * w else corners[it] * h }
        m.setPolyToPoly(
            floatArrayOf(0f, 0f, page.width.toFloat(), 0f, page.width.toFloat(), page.height.toFloat(), 0f, page.height.toFloat()), 0,
            dst, 0, 4,
        )
        c.drawBitmap(page, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        if (shadow) {
            p.shader = android.graphics.RadialGradient(
                w * 0.25f, h * 0.15f, w * 1.1f, Color.argb(0, 0, 0, 0), Color.argb(110, 0, 0, 0), Shader.TileMode.CLAMP,
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }
        return b
    }

    fun noisy(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val px = IntArray(w * h)
        var seed = 12345
        for (i in px.indices) {
            seed = seed * 1103515245 + 12345
            val v = (seed ushr 16) and 0xFF
            px[i] = Color.rgb(v, (v * 3) and 0xFF, (v * 7) and 0xFF)
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
        return b
    }

    fun saveJpeg(b: Bitmap, f: File, q: Int = 92): File {
        f.parentFile?.mkdirs()
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, q, it) }
        return f
    }

    /** PDF فيه نص حقيقي (عربي وإنجليزي) بخط مدمج. الكلام بيتكتب في أول صفحة، والباقي صفحات مرقّمة. */
    fun textPdf(f: File, pages: Int, vararg lines: String): File {
        PDDocument().use { d ->
            val font = TextLayer.font(d)!!
            for (n in 1..pages) {
                val page = PDPage(PDRectangle(595f, 842f))
                d.addPage(page)
                PDPageContentStream(d, page).use { cs ->
                    val list = if (n == 1) lines.toList() else listOf("Section $n", "This is page number $n of the sample document", "صفحة رقم $n من الملف")
                    list.forEachIndexed { i, l ->
                        // زي أي برنامج حقيقي: كلمات مرسومة شمال ليمين
                        val rtl = l.any { PdfText.isRtl(it) }
                        val shown = if (rtl) l.split(' ').reversed().joinToString(" ") { TextLayer.visual(it) } else l
                        val size = if (i == 0 && lines.size > 3) 26f else 18f
                        val x = if (rtl) 535f - font.getStringWidth(shown) / 1000f * size else 60f
                        cs.beginText(); cs.setFont(font, size); cs.newLineAtOffset(x, 760f - i * 40f); cs.showText(shown); cs.endText()
                    }
                }
            }
            f.parentFile?.mkdirs()
            d.save(f)
        }
        return f
    }

    /** نموذج فيه خانتين كتابة ومربع اختيار. */
    fun formPdf(f: File): File {
        PDDocument().use { d ->
            val page = PDPage(PDRectangle(595f, 842f))
            d.addPage(page)
            PDPageContentStream(d, page).use { cs ->
                listOf("Full name" to 706f, "City" to 656f).forEach { (t, y) ->
                    cs.beginText(); cs.setFont(PDType1Font.HELVETICA, 13f); cs.newLineAtOffset(70f, y); cs.showText(t); cs.endText()
                    cs.addRect(200f, y - 6f, 250f, 24f); cs.stroke()
                }
            }
            val form = PDAcroForm(d)
            d.documentCatalog.acroForm = form
            val res = PDResources()
            res.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
            form.defaultResources = res
            form.defaultAppearance = "/Helv 0 Tf 0 g"
            fun text(name: String, y: Float) {
                val t = PDTextField(form)
                t.partialName = name
                t.defaultAppearance = "/Helv 12 Tf 0 g"
                val w = t.widgets[0]
                w.rectangle = PDRectangle(200f, y, 250f, 24f)
                w.page = page
                page.annotations.add(w)
                form.fields.add(t)
            }
            text("Full name", 700f)
            text("City", 650f)
            f.parentFile?.mkdirs()
            d.save(f)
        }
        return f
    }

    /** وش أو ضهر بطاقة تجريبية (بيانات وهمية). */
    fun card(front: Boolean): Bitmap = Bitmap.createBitmap(1586, 1000, Bitmap.Config.ARGB_8888).apply {
        val c = Canvas(this)
        c.drawColor(if (front) Color.rgb(214, 232, 245) else Color.rgb(236, 226, 206))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(30, 58, 138); textSize = 90f; typeface = Typeface.DEFAULT_BOLD }
        c.drawRect(0f, 0f, 1586f, 150f, p)
        c.drawText(if (front) "SAMPLE CARD" else "BACK SIDE", 460f, 420f, p)
        if (front) c.drawRect(80f, 260f, 360f, 640f, p) else c.drawRect(80f, 760f, 1500f, 900f, p)
        p.color = Color.rgb(90, 90, 90)
        for (i in 0 until 4) c.drawRect(460f, 500f + i * 70, 460f + 700f - i * 120, 520f + i * 70, p)
    }

    fun shot(ctx: Context, name: String, bmp: Bitmap) {
        MediaSaver.save(ctx, "shots", "$name.png", "image/png") { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun screen(ctx: Context, name: String) {
        val b = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        if (b != null) shot(ctx, name, b) else log("screenshot failed: $name")
    }
}
