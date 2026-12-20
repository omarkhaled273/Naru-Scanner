package com.naru.scanner.ui.tool

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import com.naru.scanner.data.Library
import com.naru.scanner.pdf.CompressLevel
import com.naru.scanner.pdf.ImageExport
import com.naru.scanner.pdf.ImgFormat
import com.naru.scanner.pdf.NumPos
import com.naru.scanner.pdf.PageEntry
import com.naru.scanner.pdf.PageFit
import com.naru.scanner.pdf.PasswordRequired
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.pdf.Progress
import com.naru.scanner.pdf.TextBitmap
import com.naru.scanner.pdf.UserError
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.annotate.InkColors
import com.naru.scanner.util.MediaSaver
import com.naru.scanner.util.formatSize
import com.naru.scanner.util.normalizeDigits
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.timestamp
import com.naru.scanner.util.toArabicDigits
import java.io.File

enum class ExtractMode { ORIGINAL, PAGES }
enum class SplitMode { RANGES, EVERY }

sealed interface ToolResult {
    val title: String
    val note: String?

    class Pdf(val files: List<File>, override val note: String? = null, override val title: String = "تم بنجاح") : ToolResult
    class Images(override val title: String, override val note: String?) : ToolResult
}

/** إعدادات كل الأدوات (كل أداة بتستخدم اللي يخصها). */
class ToolOptions(val tool: Tool) {
    var pageCount by mutableIntStateOf(0)
    var locked by mutableStateOf(false)

    var outName by mutableStateOf("")

    var extractMode by mutableStateOf(if (tool == Tool.PDF_TO_IMAGES) ExtractMode.PAGES else ExtractMode.ORIGINAL)
    var dpi by mutableIntStateOf(300)
    var format by mutableStateOf(ImgFormat.PNG)
    var skipSmall by mutableStateOf(true)

    var fit by mutableStateOf(PageFit.IMAGE)

    var splitMode by mutableStateOf(SplitMode.RANGES)
    var ranges by mutableStateOf("")
    var everyN by mutableStateOf("1")

    var wmText by mutableStateOf("")
    var wmOpacity by mutableFloatStateOf(0.22f)
    var wmSize by mutableFloatStateOf(0.75f)
    var wmColor by mutableIntStateOf(0)
    var wmAngle by mutableFloatStateOf(45f)

    var numPos by mutableStateOf(NumPos.BOTTOM_CENTER)
    var numStyle by mutableIntStateOf(0)
    var arabicDigits by mutableStateOf(false)
    var numSize by mutableFloatStateOf(11f)

    var level by mutableStateOf(CompressLevel.MEDIUM)

    var pw1 by mutableStateOf("")
    var pw2 by mutableStateOf("")
    var unlockPw by mutableStateOf("")

    fun actionLabel(): String = when (tool) {
        Tool.IMAGES_TO_PDF -> "اعمل PDF"
        Tool.EXTRACT_IMAGES, Tool.PDF_TO_IMAGES -> if (extractMode == ExtractMode.ORIGINAL) "استخرج الصور" else "حوّل الصفحات لصور"
        Tool.MERGE -> "ادمج الملفات"
        Tool.SPLIT -> if (splitMode == SplitMode.RANGES) "استخرج الصفحات" else "قسّم الملف"
        Tool.WATERMARK -> "ضيف العلامة المائية"
        Tool.PAGE_NUMBERS -> "رقّم الصفحات"
        Tool.COMPRESS -> "اضغط الملف"
        Tool.PROTECT -> "احمي الملف"
        Tool.UNLOCK -> "شيل كلمة السر"
        else -> "ابدأ"
    }

    fun numberLabel(p: Int, total: Int): String {
        val s = when (numStyle) {
            1 -> "$p / $total"
            2 -> "صفحة $p من $total"
            else -> "$p"
        }
        return if (arabicDigits) toArabicDigits(s) else s
    }
}

private fun base(inputs: List<File>): String = stripPdf(inputs.firstOrNull()?.name ?: "مستند")

/** بيشغّل الأداة (على IO thread). */
suspend fun execute(
    ctx: Context,
    tool: Tool,
    inputs: List<File>,
    images: List<Uri>,
    o: ToolOptions,
    password: String?,
    progress: Progress,
): ToolResult {
    val src = inputs.firstOrNull()
    val name = base(inputs)
    fun out(suffix: String) = Library.newFile(ctx, "$name - $suffix")

    return when (tool) {
        Tool.IMAGES_TO_PDF -> {
            if (images.isEmpty()) throw UserError("اختار صورة واحدة على الأقل")
            val f = Library.newFile(ctx, o.outName.ifBlank { "صور " + timestamp() })
            PdfOps.imagesToPdf(ctx, images, f, o.fit, progress)
            ToolResult.Pdf(listOf(f), "${images.size} صورة في ملف واحد")
        }

        Tool.MERGE -> {
            if (inputs.size < 2) throw UserError("اختار ملفين على الأقل")
            val f = Library.newFile(ctx, o.outName.ifBlank { "مدمج " + timestamp() })
            PdfOps.merge(inputs, f)
            ToolResult.Pdf(listOf(f), "اتدمج ${inputs.size} ملفات")
        }

        Tool.SPLIT -> {
            src ?: throw UserError("اختار ملف")
            if (o.splitMode == SplitMode.RANGES) {
                val total = PdfOps.pageCount(src, password)
                val idx = PdfOps.parseRanges(o.ranges, total)
                if (idx.isEmpty()) throw UserError("اكتب أرقام صفحات صح من 1 لـ $total (مثال: 1-3, 5)")
                val f = out("صفحات " + normalizeDigits(o.ranges).replace(Regex("[^0-9,\\-]"), "").take(30))
                PdfOps.organize(src, password, f, idx.map { PageEntry(it) })
                ToolResult.Pdf(listOf(f), "${idx.size} صفحة في ملف جديد")
            } else {
                val n = normalizeDigits(o.everyN).trim().toIntOrNull()
                if (n == null || n < 1) throw UserError("اكتب رقم صحيح لعدد الصفحات في كل جزء")
                val files = PdfOps.splitEvery(src, password, n) { i -> out("جزء $i") }
                ToolResult.Pdf(files, "اتقسم لـ ${files.size} ملفات")
            }
        }

        Tool.WATERMARK -> {
            src ?: throw UserError("اختار ملف")
            if (o.wmText.isBlank()) throw UserError("اكتب نص العلامة المائية")
            val mark = TextBitmap.render(
                o.wmText.trim(), InkColors[o.wmColor].toArgb(), 180f, bold = true,
                alpha = (o.wmOpacity * 255).toInt(),
            )
            val f = out("علامة مائية")
            PdfOps.watermark(src, password, f, mark, o.wmSize, o.wmAngle, progress)
            mark.recycle()
            ToolResult.Pdf(listOf(f))
        }

        Tool.PAGE_NUMBERS -> {
            src ?: throw UserError("اختار ملف")
            val f = out("مرقّم")
            PdfOps.pageNumbers(
                src, password, f, o.numPos, o.numSize * 1.45f,
                label = { p, t -> TextBitmap.render(o.numberLabel(p, t), 0xFF2B2B2B.toInt(), 96f) },
                progress = progress,
            )
            ToolResult.Pdf(listOf(f))
        }

        Tool.COMPRESS -> {
            src ?: throw UserError("اختار ملف")
            val before = src.length()
            val f = out("مضغوط")
            PdfOps.compress(src, password, f, o.level, progress)
            val after = f.length()
            if (after >= before * 0.97) {
                f.delete()
                ToolResult.Pdf(emptyList(), "الملف ده مضغوط أصلاً (أو مفيهوش صور تقيلة)، فمش هيصغر أكتر. جرّب «ضغط قوي».", title = "مفيش فرق")
            } else {
                val pct = ((1 - after.toDouble() / before) * 100).toInt()
                ToolResult.Pdf(listOf(f), "${formatSize(before)} ← ${formatSize(after)}  (أصغر بـ $pct%)")
            }
        }

        Tool.PROTECT -> {
            src ?: throw UserError("اختار ملف")
            if (o.pw1.length < 4) throw UserError("كلمة السر لازم تكون 4 حروف أو أكتر")
            if (o.pw1 != o.pw2) throw UserError("كلمتين السر مش زي بعض")
            val f = out("محمي")
            PdfOps.protect(src, password, f, o.pw1, "")
            ToolResult.Pdf(listOf(f), "الملف الجديد مش هيتفتح غير بكلمة السر. احفظها كويس!")
        }

        Tool.UNLOCK -> {
            src ?: throw UserError("اختار ملف")
            if (!PdfOps.isEncrypted(src)) {
                ToolResult.Pdf(emptyList(), "الملف ده مش محمي بكلمة سر أصلاً.", title = "مفيش حاجة تتشال")
            } else {
                val f = out("بدون كلمة سر")
                PdfOps.unlock(src, o.unlockPw.ifEmpty { null }, f)
                ToolResult.Pdf(listOf(f), "النسخة الجديدة بتتفتح من غير كلمة سر.")
            }
        }

        Tool.EXTRACT_IMAGES, Tool.PDF_TO_IMAGES -> {
            src ?: throw UserError("اختار ملف")
            val folder = name
            if (o.extractMode == ExtractMode.ORIGINAL) {
                val st = ImageExport.extractOriginal(ctx, src, password, folder, o.skipSmall, progress)
                if (st.saved == 0) {
                    val why = if (st.small > 0) "فيه ${st.small} صورة صغيرة (أيقونات) اتجاهلت. شيل علامة «تجاهل الصور الصغيرة» لو عايزها."
                    else "الملف ده مفيهوش صور متخزنة (غالباً نص بس). جرّب «تحويل الصفحات لصور»."
                    ToolResult.Images("مفيش صور", why)
                } else {
                    val parts = mutableListOf("اتحفظت في المعرض: ${MediaSaver.displayPath(folder)}")
                    if (st.exactCopies > 0) parts.add("${st.exactCopies} منهم اتنسخوا زي ما هما بالظبط (نفس الجودة الأصلية 100%)")
                    if (st.failed > 0) parts.add("${st.failed} صورة بصيغة مش مدعومة اتجاهلت")
                    ToolResult.Images("اتستخرج ${st.saved} صورة", parts.joinToString("\n"))
                }
            } else {
                val renderable = canRender(src)
                val file = if (renderable) src else {
                    val pw = password ?: throw PasswordRequired()
                    PdfOps.decryptToTemp(ctx, src, pw)
                }
                try {
                    val n = ImageExport.renderPages(ctx, file, o.dpi, o.format, folder, null, progress)
                    ToolResult.Images("اتحفظ $n صورة", "بدقة ${o.dpi} DPI في المعرض: ${MediaSaver.displayPath(folder)}")
                } finally {
                    if (file != src) file.delete()
                }
            }
        }

        else -> throw UserError("الأداة دي ليها شاشة خاصة")
    }
}

private suspend fun canRender(f: File): Boolean = try {
    PdfSession.open(f).closeNow()
    true
} catch (se: SecurityException) {
    false
}
