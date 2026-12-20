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
}
