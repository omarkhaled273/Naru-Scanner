package com.naru.scanner.ui.tool

import android.content.Context
import com.naru.scanner.i18n.I18n
import com.naru.scanner.i18n.Str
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
import com.naru.scanner.pdf.PdfTools
import com.naru.scanner.pdf.PhotoGrid
import com.naru.scanner.ocr.OcrLang
import com.naru.scanner.settings.ScanFilter
import com.naru.scanner.pdf.Progress
import com.naru.scanner.pdf.TextBitmap
import com.naru.scanner.pdf.UserError
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.annotate.InkColors
import com.naru.scanner.util.MediaSaver
import com.naru.scanner.util.formatSize
import com.naru.scanner.util.normalizeDigits
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.prettyStamp
import com.naru.scanner.util.toArabicDigits
import java.io.File

enum class ExtractMode { ORIGINAL, PAGES }
enum class SplitMode { RANGES, EVERY }

sealed interface ToolResult {
    val title: String
    val note: String?

    class Pdf(val files: List<File>, override val note: String? = null, override val title: String = I18n.s.successTitle) : ToolResult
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

    var grid by mutableStateOf(PhotoGrid.FOUR)
    var gridFill by mutableStateOf(false)
    var gridRepeat by mutableStateOf(false)

    var shadow by mutableStateOf(ScanFilter.ENHANCED)
    var shadowStrength by mutableFloatStateOf(com.naru.scanner.scan.Filters.NORMAL)
    var ocrLang by mutableStateOf(OcrLang.BOTH)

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

    fun actionLabel(s: Str): String = when (tool) {
        Tool.IMAGES_TO_PDF, Tool.PHOTOS_A4 -> s.aImages
        Tool.SHADOWS -> s.aShadows
        Tool.SEARCHABLE -> s.aSearchable
        Tool.EXTRACT_IMAGES, Tool.PDF_TO_IMAGES -> if (extractMode == ExtractMode.ORIGINAL) s.aExtract else s.aRender
        Tool.MERGE -> s.aMerge
        Tool.SPLIT -> if (splitMode == SplitMode.RANGES) s.aExtractPages else s.aSplit
        Tool.WATERMARK -> s.aWatermark
        Tool.PAGE_NUMBERS -> s.aNumbers
        Tool.COMPRESS -> s.aCompress
        Tool.PROTECT -> s.aProtect
        Tool.UNLOCK -> s.aUnlock
        else -> s.start
    }

    fun numberLabel(p: Int, total: Int): String {
        val s = when (numStyle) {
            1 -> "$p / $total"
            2 -> I18n.s.pageWord(p, total)
            else -> "$p"
        }
        return if (arabicDigits) toArabicDigits(s) else s
    }
}

private fun base(inputs: List<File>): String = stripPdf(inputs.firstOrNull()?.name ?: I18n.s.tabDocs)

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
    val s = I18n.s
    val src = inputs.firstOrNull()
    val name = base(inputs)
    fun out(suffix: String) = Library.newFile(ctx, "$name - $suffix")

    return when (tool) {
        Tool.IMAGES_TO_PDF -> {
            if (images.isEmpty()) throw UserError(s.needImage)
            val f = Library.newFile(ctx, o.outName.ifBlank { s.sufImages + " " + prettyStamp() })
            PdfOps.imagesToPdf(ctx, images, f, o.fit, progress)
            ToolResult.Pdf(listOf(f), s.rImages(images.size))
        }

        Tool.PHOTOS_A4 -> {
            if (images.isEmpty()) throw UserError(s.needImage)
            val f = Library.newFile(ctx, o.outName.ifBlank { s.sufImages + " A4 " + prettyStamp() })
            PdfTools.photosOnA4(ctx, images, f, o.grid, o.gridFill, o.gridRepeat, progress)
            ToolResult.Pdf(listOf(f), s.rImages(images.size))
        }

        Tool.SHADOWS -> {
            src ?: throw UserError(s.needFile)
            val f = out(s.sufClean)
            val n = PdfTools.removeShadows(src, password, f, o.shadow, o.shadowStrength, progress)
            if (n == 0) ToolResult.Pdf(emptyList(), s.noScannedPages, title = s.noChange)
            else ToolResult.Pdf(listOf(f), s.rShadows(n))
        }

        Tool.SEARCHABLE -> {
            src ?: throw UserError(s.needFile)
            val render = if (canRender(src)) src else PdfOps.decryptToTemp(ctx, src, password ?: throw PasswordRequired())
            try {
                val f = out(s.sufSearchable)
                val (n, words) = PdfTools.searchable(ctx, src, render, password, f, o.ocrLang, progress)
                if (n == 0) ToolResult.Pdf(emptyList(), s.alreadySearchable, title = s.noChange)
                else ToolResult.Pdf(listOf(f), s.rSearchable(n, words))
            } finally {
                if (render != src) render.delete()
            }
        }

        Tool.MERGE -> {
            if (inputs.size < 2) throw UserError(s.needTwoFiles)
            val f = Library.newFile(ctx, o.outName.ifBlank { s.sufMerged + " " + prettyStamp() })
            PdfOps.merge(inputs, f)
            ToolResult.Pdf(listOf(f), s.rMerged(inputs.size))
        }

        Tool.SPLIT -> {
            src ?: throw UserError(s.needFile)
            if (o.splitMode == SplitMode.RANGES) {
                val total = PdfOps.pageCount(src, password)
                val idx = PdfOps.parseRanges(o.ranges, total)
                if (idx.isEmpty()) throw UserError(s.badRanges(total))
                val f = out(s.sufPages + " " + normalizeDigits(o.ranges).replace(Regex("[^0-9,\\-]"), "").take(30))
                PdfOps.organize(src, password, f, idx.map { PageEntry(it) })
                ToolResult.Pdf(listOf(f), s.rPages(idx.size))
            } else {
                val n = normalizeDigits(o.everyN).trim().toIntOrNull()
                if (n == null || n < 1) throw UserError(s.badNumber)
                val files = PdfOps.splitEvery(src, password, n) { i -> out(s.sufPart + " $i") }
                ToolResult.Pdf(files, s.rSplit(files.size))
            }
        }

        Tool.WATERMARK -> {
            src ?: throw UserError(s.needFile)
            if (o.wmText.isBlank()) throw UserError(s.needWatermark)
            val mark = TextBitmap.render(
                o.wmText.trim(), InkColors[o.wmColor].toArgb(), 180f, bold = true,
                alpha = (o.wmOpacity * 255).toInt(),
            )
            val f = out(s.sufWatermark)
            PdfOps.watermark(src, password, f, mark, o.wmSize, o.wmAngle, progress)
            mark.recycle()
            ToolResult.Pdf(listOf(f))
        }

        Tool.PAGE_NUMBERS -> {
            src ?: throw UserError(s.needFile)
            val f = out(s.sufNumbered)
            PdfOps.pageNumbers(
                src, password, f, o.numPos, o.numSize * 1.9f,
                label = { p, t -> TextBitmap.render(o.numberLabel(p, t), 0xFF2B2B2B.toInt(), 96f) },
                progress = progress,
            )
            ToolResult.Pdf(listOf(f))
        }

        Tool.COMPRESS -> {
            src ?: throw UserError(s.needFile)
            val before = src.length()
            val f = out(s.sufCompressed)
            PdfOps.compress(src, password, f, o.level, progress)
            val after = f.length()
            if (after >= before * 0.97) {
                f.delete()
                ToolResult.Pdf(emptyList(), s.alreadySmall, title = s.noChange)
            } else {
                val pct = ((1 - after.toDouble() / before) * 100).toInt()
                ToolResult.Pdf(listOf(f), s.rCompress(formatSize(before), formatSize(after), pct))
            }
        }

        Tool.PROTECT -> {
            src ?: throw UserError(s.needFile)
            if (o.pw1.length < 4) throw UserError(s.shortPassword)
            if (o.pw1 != o.pw2) throw UserError(s.passwordsDiffer)
            val f = out(s.sufProtected)
            PdfOps.protect(src, password, f, o.pw1, "")
            ToolResult.Pdf(listOf(f), s.rProtect)
        }

        Tool.UNLOCK -> {
            src ?: throw UserError(s.needFile)
            if (!PdfOps.isEncrypted(src)) {
                ToolResult.Pdf(emptyList(), s.notLockedBody, title = s.notLocked)
            } else {
                val f = out(s.sufUnlocked)
                PdfOps.unlock(src, o.unlockPw.ifEmpty { null }, f)
                ToolResult.Pdf(listOf(f), s.rUnlock)
            }
        }

        Tool.EXTRACT_IMAGES, Tool.PDF_TO_IMAGES -> {
            src ?: throw UserError(s.needFile)
            val folder = name
            if (o.extractMode == ExtractMode.ORIGINAL) {
                val st = ImageExport.extractOriginal(ctx, src, password, folder, o.skipSmall, progress)
                if (st.saved == 0) {
                    val why = if (st.small > 0) s.smallSkipped(st.small) else s.noEmbedded
                    ToolResult.Images(s.noImages, why)
                } else {
                    val parts = mutableListOf(s.savedIn(MediaSaver.displayPath(folder)))
                    if (st.exactCopies > 0) parts.add(s.exactCopies(st.exactCopies))
                    if (st.failed > 0) parts.add(s.unsupported(st.failed))
                    ToolResult.Images(s.extracted(st.saved), parts.joinToString("\n"))
                }
            } else {
                val renderable = canRender(src)
                val file = if (renderable) src else {
                    val pw = password ?: throw PasswordRequired()
                    PdfOps.decryptToTemp(ctx, src, pw)
                }
                try {
                    val n = ImageExport.renderPages(ctx, file, o.dpi, o.format, folder, null, progress)
                    ToolResult.Images(s.rendered(n), s.renderedBody(o.dpi, MediaSaver.displayPath(folder)))
                } finally {
                    if (file != src) file.delete()
                }
            }
        }

        else -> throw UserError(s.toolHasScreen)
    }
}

private suspend fun canRender(f: File): Boolean = try {
    PdfSession.open(f).closeNow()
    true
} catch (se: SecurityException) {
    false
}
