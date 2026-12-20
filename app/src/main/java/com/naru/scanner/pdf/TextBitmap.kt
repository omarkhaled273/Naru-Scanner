package com.naru.scanner.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.ceil
import kotlin.math.max

/**
 * بيرسم النص كصورة شفافة عالية الدقة. ده بيخلي العربي يطلع متشكّل صح جوه الـ PDF
 * (مكتبات PDF مش بتدعم تشكيل الحروف العربي).
 */
object TextBitmap {

    fun render(
        text: String,
        color: Int,
        textSizePx: Float = 140f,
        bold: Boolean = false,
        alpha: Int = 255,
        align: Layout.Alignment = Layout.Alignment.ALIGN_CENTER,
    ): Bitmap {
        val content = text.ifEmpty { " " }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.alpha = alpha.coerceIn(0, 255)
            textSize = textSizePx
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        // نصغّر الخط لو السطر هيطلع عريض أوي
        var widest = content.split('\n').maxOf { paint.measureText(it) }
        if (widest > 6000f) {
            paint.textSize = textSizePx * 6000f / widest
            widest = content.split('\n').maxOf { paint.measureText(it) }
        }
        val layoutWidth = max(1, ceil(widest).toInt() + 4)
        val layout = StaticLayout.Builder.obtain(content, 0, content.length, paint, layoutWidth)
            .setAlignment(align)
            .setIncludePad(true)
            .build()
        val pad = (paint.textSize * 0.12f).toInt().coerceAtLeast(4)
        val bmp = Bitmap.createBitmap(layoutWidth + pad * 2, layout.height + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.translate(pad.toFloat(), pad.toFloat())
        layout.draw(canvas)
        return bmp
    }

    fun lineCount(text: String): Int = text.ifEmpty { " " }.split('\n').size
}
