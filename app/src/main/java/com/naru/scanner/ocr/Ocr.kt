package com.naru.scanner.ocr

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.pdf.PdfText
import com.naru.scanner.pdf.TextLine
import com.naru.scanner.pdf.TextPage
import com.naru.scanner.pdf.TextWord
import com.naru.scanner.scan.Filters
import com.naru.scanner.scan.ScanProcessor
import com.naru.scanner.settings.ScanFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

enum class OcrLang(val code: String) { BOTH("ara+eng"), AR("ara"), EN("eng") }

/** قراءة الكلام من الصور على الموبايل نفسه (عربي وإنجليزي) من غير إنترنت. */
object Ocr {
    private val mutex = Mutex()
    private val invisible = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")

    private fun data(ctx: Context): File {
        val root = File(ctx.noBackupFilesDir, "ocr")
        val dir = File(root, "tessdata").also { it.mkdirs() }
        for (l in listOf("ara", "eng")) {
            val f = File(dir, "$l.traineddata")
            if (f.length() > 100_000) continue
            val tmp = File(dir, "$l.tmp")
            ctx.assets.open("tessdata/$l.traineddata").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(f)
        }
        return root
    }

    class Engine internal constructor(private val api: TessBaseAPI) {
        /** بيقرا صورة صفحة. w,h = مقاس الصفحة بالـ points (الأماكن بترجع بيهم). */
        fun read(src: Bitmap, w: Float, h: Float): TextPage {
            // الضل والإضاءة المش متساوية بيلخبطوا القراءة: بننضّف الصورة الأول
            val b = ScanProcessor.ensureMutable(src.copy(Bitmap.Config.ARGB_8888, true))
            Filters.apply(b, ScanFilter.GRAY)
            val kx = w / b.width
            val ky = h / b.height
            val lines = ArrayList<TextLine>()
            try {
                api.setImage(b)
                api.getUTF8Text()
                val it = api.resultIterator ?: return TextPage(emptyList(), ocr = true)
                val cur = ArrayList<TextWord>()
                fun flush() { PdfText.lineOf(cur)?.let { l -> lines.add(l) }; cur.clear() }
                it.begin()
                do {
                    if (it.isAtBeginningOf(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)) flush()
                    val t = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)?.replace(invisible, "")?.trim().orEmpty()
                    val conf = it.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                    if (t.isEmpty() || conf < 25f) continue
                    // علامة لوحدها بثقة قليلة = وسخ على الورقة
                    if (t.none { c -> c.isLetterOrDigit() } && conf < 60f) continue
                    val r = it.getBoundingBox(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                    if (r == null || r.size < 4 || r[2] <= r[0] || r[3] <= r[1]) continue
                    cur.add(TextWord(t, r[0] * kx, r[1] * ky, (r[2] - r[0]) * kx, (r[3] - r[1]) * ky))
                } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
                flush()
                it.delete()
            } finally {
                api.clear()
                b.recycle()
            }
            return TextPage(lines, ocr = true)
        }
    }

    /** بيفتح المحرك، يشغّل الشغل، ويقفله (محرك واحد بس في نفس الوقت عشان الذاكرة). */
    suspend fun <T> use(ctx: Context, lang: OcrLang, block: suspend (Engine) -> T): T = mutex.withLock {
        withContext(Dispatchers.Default) {
            val api = TessBaseAPI()
            try {
                val root = withContext(Dispatchers.IO) { data(ctx) }
                check(api.init(root.absolutePath, lang.code)) { "ocr init" }
                api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                block(Engine(api))
            } finally {
                api.recycle()
            }
        }
    }

    /**
     * كلام الملف كله: من طبقة النص لو موجودة، ومن الصورة للصفحات الممسوحة.
     * forceOcr = اقرا من الصورة حتى لو فيه نص (مفيد لو النص المتخزن بايظ).
     */
    suspend fun readFile(
        ctx: Context, file: File, lang: OcrLang, forceOcr: Boolean, allowOcr: Boolean = true,
        maxPages: Int = Int.MAX_VALUE, onPage: suspend (Int, Int, TextPage) -> Unit,
    ) {
        val layer = withContext(Dispatchers.IO) {
            PdfOps.open(file, null).use { doc ->
                (0 until minOf(doc.numberOfPages, maxPages)).map { i ->
                    if (forceOcr) null else runCatching { PdfText.page(doc, i) }.getOrNull()?.takeIf { it.letters >= 12 }
                }
            }
        }
        val n = layer.size
        val need = layer.any { it == null }
        if (!need || !allowOcr) {
            layer.forEachIndexed { i, p -> onPage(i, n, p ?: TextPage(emptyList())) }
            return
        }
        val session = PdfSession.open(file)
        try {
            val sizes = session.allSizes()
            use(ctx, lang) { engine ->
                for (i in 0 until n) {
                    currentCoroutineContext().ensureActive()
                    val have = layer[i]
                    val page = have ?: session.renderDpi(i, 300, 12_000_000L)?.let { b ->
                        engine.read(b, sizes[i][0].toFloat(), sizes[i][1].toFloat()).also { b.recycle() }
                    } ?: TextPage(emptyList(), ocr = true)
                    onPage(i, n, page)
                }
            }
        } finally {
            session.closeNow()
        }
    }
}
