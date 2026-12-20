package com.naru.scanner.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt
import android.graphics.Matrix as AMatrix

object ImageLoader {

    private fun isJpeg(ctx: Context, uri: Uri): Boolean = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use {
            val b = ByteArray(3)
            it.read(b) == 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()
        } ?: false
    }.getOrDefault(false)

    private fun orientation(ctx: Context, uri: Uri): Int = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

    /** يفك الصورة ويصغّرها لو أكبر من maxDim، ويعدّل لفّتها حسب EXIF. */
    fun decode(ctx: Context, uri: Uri, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        // بنفك بأقل تصغير يفضل بعده الضلع ≥ المطلوب، وبعدين بنصغّر بدقة (عشان المعاينة تبقى حادة)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val big = max(bmp.width, bmp.height)
        if (big > maxDim) {
            val f = maxDim.toFloat() / big
            val scaled = Bitmap.createScaledBitmap(
                bmp, (bmp.width * f).roundToInt().coerceAtLeast(1), (bmp.height * f).roundToInt().coerceAtLeast(1), true,
            )
            if (scaled != bmp) bmp.recycle()
            bmp = scaled
        }
        return applyOrientation(bmp, orientation(ctx, uri))
    }

    private fun applyOrientation(bmp: Bitmap, o: Int): Bitmap {
        val m = AMatrix()
        when (o) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return bmp
        }
        val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (r != bmp) bmp.recycle()
        return r
    }

    /**
     * يحوّل صورة لعنصر PDF. صور JPEG المعدولة بتتحط زي ما هي بالظبط (من غير إعادة ضغط)
     * عشان الجودة تفضل 100%.
     */
    fun toXObject(ctx: Context, doc: PDDocument, uri: Uri): PDImageXObject {
        val o = orientation(ctx, uri)
        if (isJpeg(ctx, uri) && (o == ExifInterface.ORIENTATION_NORMAL || o == ExifInterface.ORIENTATION_UNDEFINED)) {
            val raw = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { JPEGFactory.createFromStream(doc, it) }
            }.getOrNull()
            if (raw != null) return raw
        }
        val bmp = decode(ctx, uri, 6000) ?: throw IOException("صورة مش مدعومة")
        return try {
            if (bmp.hasAlpha()) LosslessFactory.createFromImage(doc, bmp)
            else JPEGFactory.createFromImage(doc, bmp, 0.93f)
        } finally {
            bmp.recycle()
        }
    }
}
