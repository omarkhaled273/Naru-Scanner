package com.naru.scanner

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.naru.scanner.TestUtil.log
import com.naru.scanner.pdf.CompressLevel
import com.naru.scanner.pdf.ImageExport
import com.naru.scanner.pdf.ImgFormat
import com.naru.scanner.pdf.NumPos
import com.naru.scanner.pdf.PageEntry
import com.naru.scanner.pdf.PageFit
import com.naru.scanner.pdf.PasswordRequired
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.pdf.Placement
import com.naru.scanner.pdf.TextBitmap
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EngineTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File
    private val noop: (Int, Int) -> Unit = { _, _ -> }

    @Before
    fun setup() {
        dir = File(ctx.cacheDir, "enginetest").apply { deleteRecursively(); mkdirs() }
    }

    private fun pages(f: File) = PdfOps.pageCount(f)

    /** يرسم صفحة من ملف PDF كصورة ويحفظها عشان نشوفها بعينينا. */
    private fun shotPage(f: File, page: Int, name: String) = runBlocking {
        val s = PdfSession.open(f)
        try {
            val b = s.render(page, 900)
            assertNotNull("render $name", b)
            TestUtil.shot(ctx, name, b!!)
        } finally {
            s.closeNow()
        }
    }

    @Test
    fun imagesToPdfKeepsExactJpegAndExtractsIt() {
        val imgs = listOf(
            TestUtil.saveJpeg(TestUtil.page("عقد", Color.rgb(232, 93, 4)), File(dir, "a.jpg")),
            TestUtil.saveJpeg(TestUtil.page("Landscape", Color.rgb(30, 58, 138), w = 1754, h = 1240), File(dir, "b.jpg")),
            TestUtil.saveJpeg(TestUtil.page("Square", Color.rgb(46, 125, 50), w = 1200, h = 1200), File(dir, "c.jpg")),
        )
        val pdf = File(dir, "imgs.pdf")
        PdfOps.imagesToPdf(ctx, imgs.map { Uri.fromFile(it) }, pdf, PageFit.IMAGE, noop)
        assertEquals(3, pages(pdf))

        // الصورة جوه الـ PDF لازم تكون نفس بايتات الـ JPEG الأصلي بالظبط
        PdfOps.open(pdf).use { doc ->
            val res = doc.getPage(0).resources
            val x = res.getXObject(res.xObjectNames.first()) as PDImageXObject
            val raw = x.createInputStream(listOf(COSName.DCT_DECODE.name)).use { it.readBytes() }
            assertArrayEquals(imgs[0].readBytes(), raw)
        }
        val st = ImageExport.extractOriginal(ctx, pdf, null, "test-extract", true, noop)
        log("extract saved=${st.saved} exact=${st.exactCopies} failed=${st.failed}")
        assertEquals(3, st.saved)
        assertEquals(3, st.exactCopies)

        val a4 = File(dir, "a4.pdf")
        PdfOps.imagesToPdf(ctx, imgs.map { Uri.fromFile(it) }, a4, PageFit.A4, noop)
        assertEquals(3, pages(a4))
        shotPage(a4, 1, "e01_a4_landscape")
    }

    @Test
    fun mergeOrganizeSplitRanges() {
        val img = TestUtil.saveJpeg(TestUtil.page("P", Color.DKGRAY), File(dir, "p.jpg"))
        val pdf = File(dir, "base.pdf")
        PdfOps.imagesToPdf(ctx, List(3) { Uri.fromFile(img) }, pdf, PageFit.A4, noop)

        val merged = File(dir, "merged.pdf")
        PdfOps.merge(listOf(pdf, pdf), merged)
        assertEquals(6, pages(merged))

        val org = File(dir, "org.pdf")
        PdfOps.organize(merged, null, org, listOf(PageEntry(5, 90), PageEntry(0), PageEntry(2, 180)))
        assertEquals(3, pages(org))
        PdfOps.open(org).use {
            assertEquals(90, it.getPage(0).rotation)
            assertEquals(0, it.getPage(1).rotation)
            assertEquals(180, it.getPage(2).rotation)
        }
        // استبدال الملف الأصلي وهو نفسه المصدر
        PdfOps.organize(org, null, org, listOf(PageEntry(1), PageEntry(0, -90)))
        assertEquals(2, pages(org))
        PdfOps.open(org).use { assertEquals(0, it.getPage(1).rotation) }

        assertEquals(listOf(0, 1, 2, 4), PdfOps.parseRanges("1-3, 5", 6))
        assertEquals(listOf(2, 1, 0), PdfOps.parseRanges("٣-١", 6))
        assertEquals(listOf(3, 0), PdfOps.parseRanges("4،1", 6))
        assertTrue(PdfOps.parseRanges("9", 6).isEmpty())
        assertTrue(PdfOps.parseRanges("abc", 6).isEmpty())

        val parts = PdfOps.splitEvery(merged, null, 4) { i -> File(dir, "part$i.pdf") }
        assertEquals(2, parts.size)
        assertEquals(4, pages(parts[0]))
        assertEquals(2, pages(parts[1]))
        for (f in listOf(merged, org) + parts) runBlocking { PdfSession.open(f).closeNow() }
    }

    @Test
    fun overlaysWatermarkNumbersOnRotatedPages() {
        val img = TestUtil.saveJpeg(TestUtil.page("Rotate", Color.rgb(198, 40, 40)), File(dir, "r.jpg"))
        val pdf = File(dir, "r.pdf")
        PdfOps.imagesToPdf(ctx, List(4) { Uri.fromFile(img) }, pdf, PageFit.A4, noop)
        val rot = File(dir, "rot.pdf")
        PdfOps.organize(pdf, null, rot, listOf(PageEntry(0), PageEntry(1, 90), PageEntry(2, 180), PageEntry(3, 270)))

        val txt = TextBitmap.render("مرحباً Naru ✓", Color.rgb(30, 58, 138), 140f, bold = true)
        val sig = Bitmap.createBitmap(400, 160, Bitmap.Config.ARGB_8888).apply {
            val c = android.graphics.Canvas(this)
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; strokeWidth = 10f; style = android.graphics.Paint.Style.STROKE
            }
            c.drawLine(20f, 120f, 380f, 40f, p)
            c.drawCircle(200f, 80f, 50f, p)
        }
        val items = (0 until 4).flatMap { i ->
            listOf(
                // نص فوق في النص، وتوقيع تحت شمال: لازم يظهروا معدولين في كل الصفحات
                Placement(i, txt, 0.5f, 0.12f, 0.6f, opaque = false),
                Placement(i, sig, 0.2f, 0.88f, 0.25f, opaque = false),
            )
        }
        val ov = File(dir, "ov.pdf")
        PdfOps.addOverlays(rot, ov, items)
        for (i in 0 until 4) shotPage(ov, i, "e1${i}_overlay_rot${i * 90}")

        val wm = File(dir, "wm.pdf")
        val mark = TextBitmap.render("سري جداً", Color.rgb(198, 40, 40), 180f, bold = true, alpha = 70)
        PdfOps.watermark(rot, null, wm, mark, 0.75f, 45f, noop)
        shotPage(wm, 0, "e20_watermark")
        shotPage(wm, 1, "e21_watermark_rot90")

        val num = File(dir, "num.pdf")
        PdfOps.pageNumbers(rot, null, num, NumPos.BOTTOM_CENTER, 16f, { p, t ->
            TextBitmap.render("صفحة $p من $t", Color.rgb(43, 43, 43), 96f)
        }, noop)
        shotPage(num, 0, "e30_numbers")
        shotPage(num, 3, "e31_numbers_rot270")
        for (f in listOf(ov, wm, num)) assertEquals(4, pages(f))
    }

    @Test
    fun compressProtectUnlockRender() {
        val big = TestUtil.saveJpeg(TestUtil.noisy(2600, 3400), File(dir, "big.jpg"), 96)
        val pdf = File(dir, "big.pdf")
        PdfOps.imagesToPdf(ctx, listOf(Uri.fromFile(big)), pdf, PageFit.A4, noop)
        val small = File(dir, "small.pdf")
        PdfOps.compress(pdf, null, small, CompressLevel.MEDIUM, noop)
        log("compress ${pdf.length()} -> ${small.length()}")
        assertTrue(small.length() < pdf.length() * 0.7)
        runBlocking { PdfSession.open(small).closeNow() }

        val prot = File(dir, "prot.pdf")
        PdfOps.protect(small, null, prot, "1234", "")
        assertTrue(PdfOps.needsPassword(prot))
        assertTrue(PdfOps.isEncrypted(prot))
        try {
            PdfOps.open(prot, "bad")
            fail("wrong password accepted")
        } catch (e: PasswordRequired) {
            // متوقع
        }
        var rendererRefused = false
        try {
            runBlocking { PdfSession.open(prot).closeNow() }
        } catch (se: SecurityException) {
            rendererRefused = true
        }
        assertTrue("PdfRenderer should refuse protected file", rendererRefused)

        val unl = File(dir, "unl.pdf")
        PdfOps.unlock(prot, "1234", unl)
        assertFalse(PdfOps.isEncrypted(unl))
        assertEquals(1, pages(unl))

        val n = runBlocking { ImageExport.renderPages(ctx, unl, 150, ImgFormat.JPEG, "test-render", null, noop) }
        assertEquals(1, n)
        val tmp = PdfOps.decryptToTemp(ctx, prot, "1234")
        runBlocking {
            val s = PdfSession.open(tmp)
            val b = s.renderDpi(0, 600)
            assertNotNull(b)
            log("600dpi render ${b!!.width}x${b.height}")
            assertTrue(b.width > 4000)
            s.closeNow()
        }
    }

    // ───────────── محرك المسح ─────────────

    private fun scanPhoto(name: String, corners: FloatArray, rotatePageDeg: Float = 0f): File {
        val page = TestUtil.page("فاتورة Naru Invoice", Color.rgb(30, 58, 138), w = 1654, h = 2339)
        val pg = if (rotatePageDeg != 0f) {
            val m = android.graphics.Matrix().apply { postRotate(rotatePageDeg) }
            Bitmap.createBitmap(page, 0, 0, page.width, page.height, m, true)
        } else page
        val photo = TestUtil.scenePhoto(pg, 2250, 3000, corners)
        return TestUtil.saveJpeg(photo, File(dir, "$name.jpg"), 92)
    }

    @Test
    fun detectorFindsPageCorners() {
        val expected = floatArrayOf(0.12f, 0.15f, 0.86f, 0.11f, 0.92f, 0.88f, 0.08f, 0.84f)
        val f = scanPhoto("scene1", expected)
        val bmp = com.naru.scanner.scan.ScanProcessor.decode(ctx, f, 1024)!!
        val q = com.naru.scanner.scan.DocDetector.detect(bmp, 1024)
        assertNotNull("detector returned null", q)
        val pts = q!!.points
        log("detected " + pts.joinToString { "(%.3f,%.3f)".format(it.x, it.y) })
        for (i in 0 until 4) {
            val dx = kotlin.math.abs(pts[i].x - expected[i * 2])
            val dy = kotlin.math.abs(pts[i].y - expected[i * 2 + 1])
            assertTrue("corner $i off by ($dx,$dy)", dx < 0.025f && dy < 0.025f)
        }
        // ورقة مايلة بزاوية
        val f2 = scanPhoto("scene2", floatArrayOf(0.20f, 0.08f, 0.95f, 0.22f, 0.80f, 0.95f, 0.05f, 0.80f))
        val q2 = com.naru.scanner.scan.DocDetector.detect(com.naru.scanner.scan.ScanProcessor.decode(ctx, f2, 1024)!!, 1024)
        assertNotNull("rotated page not detected", q2)
        log("detected2 " + q2!!.points.joinToString { "(%.3f,%.3f)".format(it.x, it.y) })
    }

    @Test
    fun scanPipelineAllFiltersAndPdf() = runBlocking {
        com.naru.scanner.scan.ScanSession.clear(ctx)
        val src = File(com.naru.scanner.scan.ScanSession.dir(ctx), "t1.jpg")
        scanPhoto("scene3", floatArrayOf(0.12f, 0.15f, 0.86f, 0.11f, 0.92f, 0.88f, 0.08f, 0.84f)).copyTo(src, true)
        val page = com.naru.scanner.scan.ScanSession.addFile(ctx, src, null)
        assertTrue(page.detected)
        val orig = BitmapFactoryCompat.decode(src)
        TestUtil.shot(ctx, "s00_photo", Bitmap.createScaledBitmap(orig, 900, 1200, true))
        for (f in com.naru.scanner.settings.ScanFilter.entries) {
            page.filter = f
            val t0 = System.currentTimeMillis()
            val out = com.naru.scanner.scan.ScanProcessor.render(ctx, page, com.naru.scanner.scan.ScanProcessor.fullMaxSide(ctx))!!
            log("filter ${f.name} ${out.width}x${out.height} in ${System.currentTimeMillis() - t0}ms")
            TestUtil.shot(ctx, "s1${f.ordinal}_${f.name.lowercase()}", Bitmap.createScaledBitmap(out, 900, (900f * out.height / out.width).toInt(), true))
            // قص 1:1 من منطقة الكلام عشان نشوف الجودة الحقيقية
            val cw = (out.width * 0.5f).toInt(); val ch = (out.height * 0.18f).toInt()
            TestUtil.shot(ctx, "s2${f.ordinal}_${f.name.lowercase()}_crop", Bitmap.createBitmap(out, (out.width * 0.05f).toInt(), (out.height * 0.12f).toInt(), cw, ch))
            out.recycle()
        }
        page.filter = com.naru.scanner.settings.ScanFilter.ENHANCED
        val pdf = com.naru.scanner.scan.ScanSession.savePdf(ctx, "scan-test") { }
        assertEquals(1, pages(pdf))
        PdfOps.open(pdf).use { doc ->
            val res = doc.getPage(0).resources
            val x = res.getXObject(res.xObjectNames.first()) as PDImageXObject
            log("pdf image ${x.width}x${x.height}")
            assertTrue("scan too small: ${x.width}", x.width > 1400)
        }
        pdf.delete()
        com.naru.scanner.scan.ScanSession.clear(ctx)
    }

    @Test
    fun publicFolderMirror() = runBlocking {
        if (android.os.Build.VERSION.SDK_INT < 29) return@runBlocking
        com.naru.scanner.settings.Prefs.saveToFolder = true
        val img = TestUtil.saveJpeg(TestUtil.page("Mirror", Color.rgb(46, 125, 50)), File(dir, "m.jpg"))
        val f = com.naru.scanner.data.Library.newFile(ctx, "مرآة اختبار")
        PdfOps.imagesToPdf(ctx, listOf(Uri.fromFile(img)), f, PageFit.IMAGE, noop)
        com.naru.scanner.data.PublicFolder.sync(ctx)
        fun count(name: String): Int {
            val uri = android.provider.MediaStore.Files.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
            return ctx.contentResolver.query(
                uri, arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME),
                "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${android.provider.MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf("Documents/Naru Scanner%", name), null,
            )?.use { it.count } ?: 0
        }
        assertEquals("file should be in Documents/Naru Scanner", 1, count(f.name))
        val renamed = com.naru.scanner.data.Library.rename(ctx, f, "مرآة جديدة")!!
        com.naru.scanner.data.PublicFolder.sync(ctx)
        assertEquals(0, count(f.name))
        assertEquals(1, count(renamed.name))
        renamed.delete()
        com.naru.scanner.data.PublicFolder.sync(ctx)
        assertEquals(0, count(renamed.name))
        log("public folder mirror OK")
    }
}

private object BitmapFactoryCompat {
    fun decode(f: File): Bitmap = android.graphics.BitmapFactory.decodeFile(f.absolutePath)
}
