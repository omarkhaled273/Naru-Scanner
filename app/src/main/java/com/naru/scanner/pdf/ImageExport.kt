package com.naru.scanner.pdf

import android.content.Context
import android.graphics.Bitmap
import com.naru.scanner.util.MediaSaver
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale

enum class ImgFormat(val ext: String, val mime: String) {
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg"),
}

class ExtractStats {
    var saved = 0
    var failed = 0
    var small = 0
    var exactCopies = 0
}

object ImageExport {

    private val JPEG_FILTERS = listOf(COSName.DCT_DECODE.name, COSName.DCT_DECODE_ABBREVIATION.name)
    private val JPX_FILTERS = listOf(COSName.JPX_DECODE.name)

    /**
     * يستخرج الصور المتخزنة جوه الـ PDF بجودتها الأصلية:
     * صور JPEG بتتنسخ بايت ببايت زي ما هي (نفس الجودة بالظبط، من غير أي ضغط جديد)،
     * والباقي بيتحفظ PNG (من غير فقد).
     */
    fun extractOriginal(
        ctx: Context, file: File, password: String?, folder: String,
        skipSmall: Boolean, progress: Progress,
    ): ExtractStats {
        val st = ExtractStats()
        PdfOps.open(file, password).use { doc ->
            val seen: MutableSet<COSBase> = Collections.newSetFromMap(IdentityHashMap())
            val n = doc.numberOfPages
            for (i in 0 until n) {
                visit(ctx, doc.getPage(i).resources, i + 1, seen, st, folder, skipSmall, 0)
                progress(i + 1, n)
            }
        }
        return st
    }

    private fun visit(
        ctx: Context, res: PDResources?, pageNo: Int, seen: MutableSet<COSBase>,
        st: ExtractStats, folder: String, skipSmall: Boolean, depth: Int,
    ) {
        if (res == null || depth > 8) return
        for (name in res.xObjectNames.toList()) {
            val x = try {
                res.getXObject(name)
            } catch (e: Exception) {
                st.failed++
                null
            } ?: continue
            if (x is PDFormXObject) {
                visit(ctx, x.resources, pageNo, seen, st, folder, skipSmall, depth + 1)
                continue
            }
            if (x !is PDImageXObject) continue
            // لوجو علامة Naru Scanner مش من صور الملف
            if (x.cosObject.getBoolean(Branding.KEY, false)) continue
            if (!seen.add(x.cosObject)) continue
            if (x.isStencil) continue
            if (skipSmall && (x.width < 64 || x.height < 64)) {
                st.small++
                continue
            }
            val base = String.format(Locale.US, "img_%04d_p%03d", st.saved + 1, pageNo)
            try {
                if (saveImage(ctx, x, folder, base)) st.exactCopies++
                st.saved++
            } catch (t: Throwable) {
                st.failed++
            }
        }
    }

    /** بيرجع true لو الصورة اتنسخت زي ما هي بالظبط. */
    private fun saveImage(ctx: Context, x: PDImageXObject, folder: String, base: String): Boolean {
        val suffix = x.suffix ?: "png"
        val hasMask = x.mask != null || x.softMask != null
        val comps = runCatching { x.colorSpace.numberOfComponents }.getOrDefault(3)
        return when {
            suffix == "jpg" && !hasMask && comps != 4 -> {
                raw(ctx, x, folder, "$base.jpg", "image/jpeg", JPEG_FILTERS)
                true
            }
            suffix == "jpg" && !hasMask -> {
                // JPEG بألوان CMYK: نحوّله PNG عشان يظهر صح، ولو فشل ننسخه زي ما هو
                try {
                    savePng(ctx, x, folder, base)
                    false
                } catch (t: Throwable) {
                    raw(ctx, x, folder, "$base.jpg", "image/jpeg", JPEG_FILTERS)
                    true
                }
            }
            suffix == "jpx" -> {
                try {
                    savePng(ctx, x, folder, base)
                    false
                } catch (t: Throwable) {
                    raw(ctx, x, folder, "$base.jp2", "image/jp2", JPX_FILTERS)
                    true
                }
            }
            else -> {
                savePng(ctx, x, folder, base)
                false
            }
        }
    }

    private fun raw(ctx: Context, x: PDImageXObject, folder: String, name: String, mime: String, stop: List<String>) {
        x.createInputStream(stop).use { input ->
            MediaSaver.save(ctx, folder, name, mime) { out -> input.copyTo(out) }
        }
    }

    private fun savePng(ctx: Context, x: PDImageXObject, folder: String, base: String) {
        val bmp: Bitmap = x.image ?: throw IllegalStateException("no image")
        try {
            MediaSaver.save(ctx, folder, "$base.png", "image/png") { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            bmp.recycle()
        }
    }

    /** يحوّل كل صفحة لصورة بدقة DPI. pages = null يعني كل الصفحات. */
    suspend fun renderPages(
        ctx: Context, file: File, dpi: Int, format: ImgFormat, folder: String,
        pages: List<Int>?, progress: Progress,
    ): Int {
        val s = PdfSession.open(file)
        try {
            val list = pages ?: (0 until s.pageCount).toList()
            var saved = 0
            list.forEachIndexed { k, i ->
                val bmp = s.renderDpi(i, dpi) ?: return@forEachIndexed
                try {
                    withContext(Dispatchers.IO) {
                        val name = String.format(Locale.US, "page_%03d.%s", i + 1, format.ext)
                        MediaSaver.save(ctx, folder, name, format.mime) { out ->
                            if (format == ImgFormat.PNG) bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                            else bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
                        }
                    }
                    saved++
                } finally {
                    bmp.recycle()
                }
                progress(k + 1, list.size)
            }
            return saved
        } finally {
            s.closeNow()
        }
    }
}
