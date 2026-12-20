package com.naru.scanner.pdf

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.naru.scanner.data.Library
import com.naru.scanner.util.normalizeDigits
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.multipdf.Splitter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

typealias Progress = (done: Int, total: Int) -> Unit

/** الملف محتاج كلمة سر (أو الكلمة اللي اتكتبت غلط). */
class PasswordRequired : Exception("password required")

/** رسالة للمستخدم (مش خطأ برمجي). */
class UserError(message: String) : Exception(message)

/** عنصر (نص/توقيع/صورة) هيتحط على صفحة. المكان نسبي: cx,cy من 0 لـ 1 (من فوق شمال). */
class Placement(
    val page: Int,
    val bitmap: Bitmap,
    val cx: Float,
    val cy: Float,
    val widthFrac: Float,
    val opaque: Boolean,
)

data class PageEntry(val src: Int, val rotate: Int = 0)

enum class PageFit { IMAGE, A4 }

enum class NumPos { BOTTOM_CENTER, BOTTOM_RIGHT, BOTTOM_LEFT, TOP_CENTER }

enum class CompressLevel(val maxDim: Int, val quality: Int) {
    LIGHT(2400, 82), MEDIUM(1800, 68), STRONG(1300, 50)
}

/** مقاس الصفحة زي ما بتتعرض (بعد اللف) + تحويل من إحداثيات العرض لإحداثيات الـ PDF. */
internal class PageGeom(val matrix: Matrix, val width: Float, val height: Float)

object PdfOps {

    private const val MEM = 48L * 1024 * 1024

    private fun mem(): MemoryUsageSetting = MemoryUsageSetting.setupMixed(MEM)

    fun norm(r: Int): Int = ((r % 360) + 360) % 360

    /** بيفتح الملف. لو محمي ومفيش باسورد صح بيرمي PasswordRequired. */
    fun open(file: File, password: String? = null): PDDocument {
        val doc = try {
            PDDocument.load(file, password ?: "", mem())
        } catch (e: InvalidPasswordException) {
            throw PasswordRequired()
        }
        if (doc.isEncrypted) doc.setAllSecurityToBeRemoved(true)
        return doc
    }

    /** true لو الملف محتاج كلمة سر عشان يتفتح. */
    fun needsPassword(file: File): Boolean = try {
        PDDocument.load(file, "", mem()).close()
        false
    } catch (e: InvalidPasswordException) {
        true
    } catch (t: Throwable) {
        false
    }

    /** true لو الملف مشفّر بأي شكل (كلمة سر للفتح أو قيود بس). */
    fun isEncrypted(file: File): Boolean = try {
        PDDocument.load(file, "", mem()).use { it.isEncrypted }
    } catch (e: InvalidPasswordException) {
        true
    }

    fun pageCount(file: File, password: String? = null): Int = open(file, password).use { it.numberOfPages }

    internal fun PDDocument.saveTo(out: File, brand: Boolean = true) {
        // النسخة المجانية: علامة Naru Scanner صغيرة تحت كل صفحة (مرة واحدة بس)
        if (brand) runCatching { if (Branding.enabled) Branding.apply(this) else Branding.strip(this) }
        out.parentFile?.mkdirs()
        val tmp = File(out.parentFile, out.name + "." + System.nanoTime() + ".tmp")
        try {
            save(tmp)
            Library.replace(tmp, out)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    internal fun geom(page: PDPage): PageGeom {
        val box: PDRectangle = page.cropBox
        val x0 = box.lowerLeftX
        val y0 = box.lowerLeftY
        val w = box.width
        val h = box.height
        return when (norm(page.rotation)) {
            90 -> PageGeom(Matrix(0f, 1f, -1f, 0f, x0 + w, y0), h, w)
            180 -> PageGeom(Matrix(-1f, 0f, 0f, -1f, x0 + w, y0 + h), w, h)
            270 -> PageGeom(Matrix(0f, -1f, 1f, 0f, x0, y0 + h), h, w)
            else -> PageGeom(Matrix(1f, 0f, 0f, 1f, x0, y0), w, h)
        }
    }

    internal fun overlay(doc: PDDocument, page: PDPage, block: (PDPageContentStream, PageGeom) -> Unit) {
        val g = geom(page)
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.transform(g.matrix)
            block(cs, g)
        }
    }

    // ───────────────────────── صور ← PDF ─────────────────────────

    fun imagesToPdf(ctx: Context, uris: List<Uri>, out: File, fit: PageFit, progress: Progress) {
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            uris.forEachIndexed { i, uri ->
                val img = ImageLoader.toXObject(ctx, doc, uri)
                val iw = img.width.toFloat().coerceAtLeast(1f)
                val ih = img.height.toFloat().coerceAtLeast(1f)
                val page: PDPage
                val x: Float
                val y: Float
                val w: Float
                val h: Float
                if (fit == PageFit.IMAGE) {
                    var pw = 595f
                    var ph = pw * ih / iw
                    if (ph > 14000f) { pw *= 14000f / ph; ph = 14000f }
                    page = PDPage(PDRectangle(pw, ph))
                    x = 0f; y = 0f; w = pw; h = ph
                } else {
                    val land = iw > ih
                    val pw = if (land) 842f else 595f
                    val ph = if (land) 595f else 842f
                    val m = 18f
                    val s = min((pw - 2 * m) / iw, (ph - 2 * m) / ih)
                    w = iw * s; h = ih * s
                    x = (pw - w) / 2f; y = (ph - h) / 2f
                    page = PDPage(PDRectangle(pw, ph))
                }
                doc.addPage(page)
                PDPageContentStream(doc, page).use { it.drawImage(img, x, y, w, h) }
                progress(i + 1, uris.size)
            }
            doc.saveTo(out)
        }
    }

    // ───────────────────────── دمج ─────────────────────────

    fun merge(files: List<File>, out: File) {
        val tmp = File(out.parentFile, out.name + "." + System.nanoTime() + ".tmp")
        try {
            val m = PDFMergerUtility()
            files.forEach { m.addSource(it) }
            m.setDestinationFileName(tmp.absolutePath)
            m.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
            // العلامة (أو شيلها في Pro) محتاجة نفتح الناتج ونحفظه تاني
            PDDocument.load(tmp, MemoryUsageSetting.setupTempFileOnly()).use { it.saveTo(out) }
            tmp.delete()
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    // ───────────────────────── ترتيب / حذف / لف / استخراج صفحات ─────────────────────────

    internal fun materialize(p: PDPage) {
        // الخصائص الموروثة من شجرة الصفحات لازم تتثبت على الصفحة قبل ما نغيّر مكانها
        val mb = p.mediaBox
        val cb = p.cropBox
        val res = p.resources
        val rot = p.rotation
        p.mediaBox = mb
        p.cropBox = cb
        p.resources = res
        p.rotation = rot
    }

    fun organize(src: File, password: String?, out: File, entries: List<PageEntry>) {
        require(entries.isNotEmpty()) { "مفيش صفحات" }
        open(src, password).use { doc ->
            val pages = (0 until doc.numberOfPages).map { doc.getPage(it) }
            pages.forEach { materialize(it) }
            val tree = doc.pages
            val root = tree.cosObject
            root.setItem(COSName.KIDS, COSArray())
            root.setInt(COSName.COUNT, 0)
            val used = HashSet<Int>()
            for (e in entries) {
                if (e.src !in pages.indices || !used.add(e.src)) continue
                val p = pages[e.src]
                tree.add(p)
                p.rotation = norm(p.rotation + e.rotate)
            }
            doc.saveTo(out)
        }
    }

    /** "1-3, 5, 8-10" ← أرقام صفحات (من 0). بيرجع فاضي لو الكتابة غلط. */
    fun parseRanges(text: String, total: Int): List<Int> {
        val clean = normalizeDigits(text).replace('،', ',').replace('–', '-').replace('—', '-')
        val out = LinkedHashSet<Int>()
        for (part in clean.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }) {
            if ('-' in part) {
                val a = part.substringBefore('-').trim().toIntOrNull() ?: return emptyList()
                val b = part.substringAfter('-').trim().toIntOrNull() ?: return emptyList()
                if (a < 1 || b < 1 || a > total || b > total) return emptyList()
                val range = if (a <= b) a..b else a downTo b
                for (i in range) out.add(i - 1)
            } else {
                val n = part.toIntOrNull() ?: return emptyList()
                if (n < 1 || n > total) return emptyList()
                out.add(n - 1)
            }
        }
        return out.toList()
    }

    fun splitEvery(src: File, password: String?, n: Int, outFor: (Int) -> File): List<File> {
        return open(src, password).use { doc ->
            val parts = Splitter().apply { setSplitAtPage(n.coerceAtLeast(1)) }.split(doc)
            val outs = ArrayList<File>()
            try {
                parts.forEachIndexed { i, d ->
                    val f = outFor(i + 1)
                    d.saveTo(f)
                    outs.add(f)
                }
            } finally {
                parts.forEach { runCatching { it.close() } }
            }
            outs
        }
    }

    // ───────────────────────── نص / توقيع / صورة ─────────────────────────

    fun addOverlays(src: File, out: File, items: List<Placement>) {
        open(src, null).use { doc ->
            val n = doc.numberOfPages
            for ((pi, list) in items.groupBy { it.page }) {
                if (pi !in 0 until n) continue
                overlay(doc, doc.getPage(pi)) { cs, g ->
                    for (p in list) {
                        val img = if (p.opaque) JPEGFactory.createFromImage(doc, p.bitmap, 0.95f)
                        else LosslessFactory.createFromImage(doc, p.bitmap)
                        val w = p.widthFrac * g.width
                        val h = w * p.bitmap.height / p.bitmap.width.coerceAtLeast(1)
                        val x = p.cx * g.width - w / 2f
                        val y = (1f - p.cy) * g.height - h / 2f
                        cs.drawImage(img, x, y, w, h)
                    }
                }
            }
            doc.saveTo(out)
        }
    }

    // ───────────────────────── علامة مائية ─────────────────────────

    fun watermark(src: File, password: String?, out: File, mark: Bitmap, sizeFrac: Float, angleDeg: Float, progress: Progress) {
        open(src, password).use { doc ->
            val img = LosslessFactory.createFromImage(doc, mark)
            val n = doc.numberOfPages
            for (i in 0 until n) {
                overlay(doc, doc.getPage(i)) { cs, g ->
                    val w = sizeFrac * min(g.width, g.height) * 1.25f
                    val h = w * mark.height / mark.width.coerceAtLeast(1)
                    cs.transform(Matrix.getTranslateInstance(g.width / 2f, g.height / 2f))
                    cs.transform(Matrix.getRotateInstance(Math.toRadians(angleDeg.toDouble()), 0f, 0f))
                    cs.drawImage(img, -w / 2f, -h / 2f, w, h)
                }
                progress(i + 1, n)
            }
            doc.saveTo(out)
        }
    }

    // ───────────────────────── ترقيم الصفحات ─────────────────────────

    fun pageNumbers(
        src: File, password: String?, out: File, pos: NumPos, heightPt: Float,
        label: (page: Int, total: Int) -> Bitmap, progress: Progress,
    ) {
        open(src, password).use { doc ->
            val n = doc.numberOfPages
            for (i in 0 until n) {
                val bmp = label(i + 1, n)
                val img = LosslessFactory.createFromImage(doc, bmp)
                overlay(doc, doc.getPage(i)) { cs, g ->
                    val h = heightPt
                    val w = h * bmp.width / bmp.height.coerceAtLeast(1)
                    val margin = 18f
                    val x = when (pos) {
                        NumPos.BOTTOM_RIGHT -> g.width - margin - w
                        NumPos.BOTTOM_LEFT -> margin
                        else -> (g.width - w) / 2f
                    }
                    val y = if (pos == NumPos.TOP_CENTER) g.height - margin - h else margin
                    cs.drawImage(img, x, y, w, h)
                }
                bmp.recycle()
                progress(i + 1, n)
            }
            doc.saveTo(out)
        }
    }

    // ───────────────────────── ضغط ─────────────────────────

    fun compress(src: File, password: String?, out: File, level: CompressLevel, progress: Progress) {
        open(src, password).use { doc ->
            val done = IdentityHashMap<COSBase, PDImageXObject>()
            val n = doc.numberOfPages
            for (i in 0 until n) {
                compressResources(doc, doc.getPage(i).resources, level, done, 0)
                progress(i + 1, n)
            }
            doc.saveTo(out)
        }
    }

    private fun compressResources(
        doc: PDDocument, res: PDResources?, level: CompressLevel,
        done: IdentityHashMap<COSBase, PDImageXObject>, depth: Int,
    ) {
        if (res == null || depth > 8) return
        for (name in res.xObjectNames.toList()) {
            val x = try { res.getXObject(name) } catch (e: Exception) { null } ?: continue
            if (x is PDImageXObject) {
                val key: COSBase = x.cosObject
                val repl = done[key] ?: (shrink(doc, x, level) ?: x).also { done[key] = it }
                if (repl !== x) res.put(name, repl)
            } else if (x is PDFormXObject) {
                compressResources(doc, x.resources, level, done, depth + 1)
            }
        }
    }

    private fun shrink(doc: PDDocument, x: PDImageXObject, level: CompressLevel): PDImageXObject? {
        try {
            if (x.width.toLong() * x.height < 150L * 150L) return null
            if (x.isStencil || x.mask != null || x.softMask != null) return null
            val bmp = x.image ?: return null
            val big = max(bmp.width, bmp.height)
            val scaled = if (big > level.maxDim) {
                val f = level.maxDim.toFloat() / big
                Bitmap.createScaledBitmap(bmp, (bmp.width * f).roundToInt().coerceAtLeast(1), (bmp.height * f).roundToInt().coerceAtLeast(1), true)
            } else bmp
            val bytes = ByteArrayOutputStream().use { bos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, level.quality, bos)
                bos.toByteArray()
            }
            if (scaled != bmp) scaled.recycle()
            bmp.recycle()
            val oldLen = x.cosObject.length
            if (oldLen > 0 && bytes.size >= oldLen) return null
            return JPEGFactory.createFromStream(doc, ByteArrayInputStream(bytes))
        } catch (t: Throwable) {
            return null
        }
    }

    // ───────────────────────── حماية ─────────────────────────

    fun protect(src: File, password: String?, out: File, userPw: String, ownerPw: String) {
        open(src, password).use { doc ->
            val policy = StandardProtectionPolicy(ownerPw.ifEmpty { userPw }, userPw, AccessPermission())
            policy.setEncryptionKeyLength(256)
            doc.protect(policy)
            doc.saveTo(out)
        }
    }

    fun unlock(src: File, password: String?, out: File, brand: Boolean = true) {
        open(src, password).use { doc ->
            doc.setAllSecurityToBeRemoved(true)
            doc.saveTo(out, brand)
        }
    }

    /** نسخة مؤقتة من غير باسورد (بنفس الاسم) عشان PdfRenderer يقدر يعرضها. */
    fun decryptToTemp(ctx: Context, src: File, password: String): File {
        val dir = File(Library.viewOnlyDir(ctx), System.nanoTime().toString()).also { it.mkdirs() }
        val out = File(dir, src.name)
        unlock(src, password, out, brand = false)
        return out
    }
}
