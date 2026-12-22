package com.naru.scanner

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.naru.scanner.TestUtil.log
import com.naru.scanner.data.Library
import com.naru.scanner.pdf.Branding
import com.naru.scanner.pro.Pro
import com.tom_roush.pdfbox.text.PDFTextStripper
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
import com.naru.scanner.ui.editor.EDoc
import com.naru.scanner.ui.editor.EItem
import com.naru.scanner.ui.editor.EPage
import com.naru.scanner.ui.editor.ItemType
import com.naru.scanner.ui.editor.ShapeKind
import com.naru.scanner.ui.editor.TextLayouts
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        // اختبارات المحرك بتشتغل كأنها Pro (من غير علامة) إلا اختبار العلامة نفسه
        Pro.testMode = true
    }

    private fun brandCount(f: File, page: Int): Int = PdfOps.open(f).use { doc ->
        val t = PDFTextStripper().apply { startPage = page + 1; endPage = page + 1 }.getText(doc)
        Regex(Regex.escape(Branding.TEXT)).findAll(t).count()
    }

    @Test
    fun brandingFreeOnceProRemoves() {
        try {
            Pro.testMode = false
            assertTrue(Branding.enabled)
            val img = TestUtil.saveJpeg(TestUtil.page("Branding", Color.rgb(46, 125, 50)), File(dir, "brand.jpg"))
            val pdf = File(dir, "brand.pdf")
            PdfOps.imagesToPdf(ctx, listOf(Uri.fromFile(img)), pdf, PageFit.A4, noop)
            assertEquals(1, brandCount(pdf, 0))
            // حفظ تاني (دمج) مايكررش العلامة
            val again = File(dir, "brand2.pdf")
            PdfOps.merge(listOf(pdf, pdf), again)
            assertEquals(1, brandCount(again, 0))
            assertEquals(1, brandCount(again, 1))
            shotPage(again, 0, "e20_branding_free")
            // اللوجو مش بيتحسب من صور الملف
            val st = ImageExport.extractOriginal(ctx, pdf, null, "test-brand", true, noop)
            log("brand extract saved=${st.saved}")
            assertEquals(1, st.saved)
            // صور المسح بتاخد العلامة برضه
            val b = Branding.stamp(Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) })
            var ink = 0
            for (y in 1640 until 1754) for (x in 700 until 1240) if (b.getPixel(x, y) != Color.WHITE) ink++
            log("brand image ink=$ink")
            assertTrue(ink > 300)
            TestUtil.shot(ctx, "e21_branding_image", b)

            // Pro: الملف القديم لما يتحفظ تاني العلامة بتتشال
            Pro.testMode = true
            assertFalse(Branding.enabled)
            val pro = File(dir, "brand_pro.pdf")
            PdfOps.merge(listOf(again), pro)
            assertEquals(0, brandCount(pro, 0))
            assertEquals(2, pages(pro))
            shotPage(pro, 0, "e22_branding_pro_removed")
        } finally {
            Pro.testMode = true
        }
    }

    @Test
    fun externalOpenDoesNotCopyToLibrary() {
        val img = TestUtil.saveJpeg(TestUtil.page("Outside", Color.rgb(30, 58, 138)), File(dir, "o.jpg"))
        val src = File(dir, "outside file.pdf")
        PdfOps.imagesToPdf(ctx, listOf(Uri.fromFile(img)), src, PageFit.A4, noop)
        val before = Library.list(ctx).map { it.name }.toSet()
        val f = Library.openExternal(ctx, Uri.fromFile(src))
        val f2 = Library.openExternal(ctx, Uri.fromFile(src))
        assertEquals(before, Library.list(ctx).map { it.name }.toSet())
        assertEquals("outside file.pdf", f.name)
        assertEquals(f.absolutePath, f2.absolutePath)
        assertTrue(Library.isExternal(ctx, f))
        assertFalse(Library.isInLibrary(ctx, f))
        assertEquals(1, pages(f))
        // "حفظ في ملفاتي"
        val kept = Library.keep(ctx, f)
        try {
            assertTrue(Library.isInLibrary(ctx, kept))
            assertFalse(Library.isExternal(ctx, kept))
            assertEquals(src.length(), kept.length())
        } finally {
            kept.delete()
        }
        // نسخة متفكّة بكلمة السر للعرض بس
        val locked = File(dir, "locked.pdf")
        PdfOps.protect(src, null, locked, "1234", "")
        val view = PdfOps.decryptToTemp(ctx, locked, "1234")
        assertTrue(Library.isViewOnly(ctx, view))
        assertEquals("locked.pdf", view.name)
        assertEquals(0, brandCount(view, 0))
        // المشاركة من نسخة العرض لازم تبعت الأصلي المحمي
        Library.rememberViewSource(view, locked)
        val shared = Library.viewSource(view)
        assertEquals(locked.absolutePath, shared?.absolutePath)
        assertTrue(PdfOps.isEncrypted(shared!!))
        assertFalse(PdfOps.isEncrypted(view))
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

    @Test
    fun detectorClutteredScene() {
        // ورق تاني لازق في ركن الصفحة + أرضية فاتحة: لازم القص يمسك الصفحة بس
        val expected = floatArrayOf(0.18f, 0.14f, 0.86f, 0.11f, 0.92f, 0.88f, 0.12f, 0.84f)
        val page = TestUtil.page("عقد Contract", Color.rgb(30, 58, 138), w = 1654, h = 2339)
        val photo = TestUtil.scenePhoto(page, 2250, 3000, expected, clutter = true)
        val f = TestUtil.saveJpeg(photo, File(dir, "clutter.jpg"), 92)
        val q = com.naru.scanner.scan.DocDetector.detect(com.naru.scanner.scan.ScanProcessor.decode(ctx, f, 1024)!!, 1024)
        assertNotNull("cluttered page not detected", q)
        val pts = q!!.points
        log("cluttered " + pts.joinToString { "(%.3f,%.3f)".format(it.x, it.y) })
        // صورة للمراجعة: المشهد + الإطار المكتشف
        val vis = Bitmap.createScaledBitmap(photo, 750, 1000, true).copy(Bitmap.Config.ARGB_8888, true)
        val cv = android.graphics.Canvas(vis)
        val pp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.RED; style = android.graphics.Paint.Style.STROKE; strokeWidth = 5f }
        val path = android.graphics.Path()
        pts.forEachIndexed { i, pt -> if (i == 0) path.moveTo(pt.x * 750, pt.y * 1000) else path.lineTo(pt.x * 750, pt.y * 1000) }
        path.close()
        cv.drawPath(path, pp)
        TestUtil.shot(ctx, "e_clutter_detect", vis)
        for (i in 0 until 4) {
            val dx = kotlin.math.abs(pts[i].x - expected[i * 2])
            val dy = kotlin.math.abs(pts[i].y - expected[i * 2 + 1])
            assertTrue("cluttered corner $i off by ($dx,$dy)", dx < 0.025f && dy < 0.025f)
        }
    }

    @Test
    fun fontsLoadAndImport() {
        val reg = com.naru.scanner.fonts.FontRegistry
        for (f in reg.bundled) {
            val tf = reg.base(f.id)
            assertNotNull(tf)
            if (f.res != 0) assertTrue("font ${f.id} not loaded", tf != android.graphics.Typeface.DEFAULT)
        }
        val src = File(dir, "My Signature Font.ttf")
        ctx.resources.openRawResource(com.naru.scanner.R.font.great_vibes).use { i -> src.outputStream().use { i.copyTo(it) } }
        val spec = reg.import(ctx, Uri.fromFile(src))
        assertNotNull("valid font import failed", spec)
        assertTrue(reg.userFonts.any { it.id == spec!!.id })
        assertTrue(reg.base(spec!!.id) != android.graphics.Typeface.DEFAULT)
        val bad = File(dir, "bad.ttf").apply { writeBytes(ByteArray(5000) { (it * 31).toByte() }) }
        assertTrue("invalid font accepted", reg.import(ctx, Uri.fromFile(bad)) == null)
        reg.delete(spec)
        assertFalse(reg.userFonts.any { it.id == spec.id })
        log("fonts OK: ${reg.bundled.size} bundled")
    }

    private fun px(b: Bitmap, xPt: Float, yPt: Float, wPt: Float): Int {
        val k = b.width / wPt
        return b.getPixel((xPt * k).toInt().coerceIn(0, b.width - 1), (yPt * k).toInt().coerceIn(0, b.height - 1))
    }

    @Test
    fun editorExportVectorsNotesAndPages() = runBlocking {
        val imgs = (1..2).map { i -> Uri.fromFile(TestUtil.saveJpeg(TestUtil.page("محرر Editor", Color.rgb(46, 125, 50), n = i), File(dir, "ed$i.jpg"))) }
        val src = File(dir, "editor_src.pdf")
        PdfOps.imagesToPdf(ctx, imgs, src, PageFit.IMAGE, noop)
        val ses = PdfSession.open(src)
        val sizes = ses.allSizes()
        ses.closeNow()
        val W = sizes[0][0].toFloat()
        val H = sizes[0][1].toFloat()
        val epages = listOf(EPage(1, 0, 0, W, H), EPage(2, 1, 90, W, H), EPage(3, 0, 0, W, H), EPage(4, -1, 0, W, H))
        fun item(id: Long, t: ItemType, x: Float, y: Float, w: Float, h: Float) = EItem(id, 1, t, x, y, w, h)
        var text = item(10, ItemType.TEXT, 60f, 300f, 0f, 0f).copy(text = "مرحبا Naru ١٢٣", font = "ruqaa", size = 26f, color = Color.rgb(20, 60, 200))
        text = text.copy(w = TextLayouts.naturalWidth(text))
        text = text.copy(h = TextLayouts.contentHeight(text))
        val headerGapY = H * 0.115f
        val items = listOf(
            text,
            item(11, ItemType.SHAPE, 100f, 330f + 60f, 200f, 120f).copy(color = Color.rgb(220, 20, 20), stroke = 4f, shape = ShapeKind.RECT),
            item(12, ItemType.SHAPE, 350f, 380f, 150f, 150f).copy(color = Color.rgb(20, 150, 40), stroke = 3f, fill = 0x5514A028, shape = ShapeKind.ELLIPSE),
            item(13, ItemType.SHAPE, 60f, 600f, 300f, -50f).copy(color = Color.BLACK, stroke = 3f, shape = ShapeKind.ARROW),
            item(14, ItemType.PEN, 380f, 560f, 120f, 50f).copy(color = Color.rgb(30, 136, 229), stroke = 2.5f, strokes = listOf(floatArrayOf(0f, 1f, 0.25f, 0f, 0.5f, 1f, 0.75f, 0f, 1f, 1f))),
            item(15, ItemType.MARK, 40f, headerGapY - 7f, 400f, 14f).copy(color = Color.rgb(255, 230, 0), comment = "سطر مهم"),
            item(16, ItemType.WHITEOUT, 200f, 160f, 220f, 60f).copy(fill = Color.WHITE),
            item(17, ItemType.NOTE, 520f, 120f, 0f, 0f).copy(color = Color.rgb(242, 169, 0), comment = "تعليق للاختبار", author = "Omar"),
            item(18, ItemType.SIGN, 380f, 700f, 160f, 60f).copy(color = Color.rgb(20, 40, 120), stroke = 2f, strokes = listOf(floatArrayOf(0f, 0.8f, 0.2f, 0.1f, 0.4f, 0.9f, 0.6f, 0.2f, 1f, 0.5f))),
            item(19, ItemType.IMAGE, 480f, 160f, 60f, 60f).copy(bitmap = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 0, 200)) }),
            item(20, ItemType.SHAPE, 100f, 330f + 60f, 30f, 30f).copy(page = 3, color = Color.rgb(220, 20, 20), stroke = 3f, shape = ShapeKind.CHECK),
        )
        val out = File(dir, "editor_out.pdf")
        com.naru.scanner.pdf.PdfEditor.apply(src, out, EDoc(epages, items))
        assertEquals(4, pages(out))
        PdfOps.open(out).use { d ->
            assertEquals(0, d.getPage(0).rotation)
            assertEquals(90, d.getPage(1).rotation)
            assertEquals(0, d.getPage(2).rotation)
        }
        val notes = com.naru.scanner.pdf.PdfEditor.readNotes(out)
        log("notes: " + notes.joinToString { "${it.page}:${it.text}@(%.0f,%.0f)".format(it.x, it.y) })
        assertEquals(2, notes.size)
        assertTrue(notes.any { it.text == "تعليق للاختبار" && it.author == "Omar" && kotlin.math.abs(it.x - 520f) < 2f && kotlin.math.abs(it.y - 120f) < 2f })
        assertTrue(notes.any { it.text == "سطر مهم" })

        val s2 = PdfSession.open(out)
        try {
            val b = s2.render(0, 1200)!!
            TestUtil.shot(ctx, "e_editor_page1", b)
            fun rgb(c: Int) = "(${Color.red(c)},${Color.green(c)},${Color.blue(c)})"
            val white = px(b, 310f, 190f, W)
            log("whiteout " + rgb(white))
            assertTrue("whiteout not white", Color.red(white) > 240 && Color.green(white) > 240 && Color.blue(white) > 240)
            val rect = px(b, 101.5f, 450f, W)
            log("rect " + rgb(rect))
            assertTrue("rect stroke not red", Color.red(rect) > 170 && Color.green(rect) < 90)
            val hl = px(b, 240f, headerGapY - 3f, W)
            log("highlight " + rgb(hl))
            assertTrue("highlight not yellow", Color.red(hl) > 200 && Color.green(hl) > 190 && Color.blue(hl) < 170)
            val img = px(b, 510f, 190f, W)
            log("image " + rgb(img))
            assertTrue("image missing", Color.red(img) > 150 && Color.blue(img) > 150 && Color.green(img) < 80)
            // النص: لازم يبقى فيه بكسلات زرقا جوه صندوق النص
            var blue = 0
            val k = b.width / W
            for (yy in (text.y * k).toInt() until ((text.y + text.h) * k).toInt()) for (xx in (text.x * k).toInt() until ((text.x + text.w) * k).toInt()) {
                val c = b.getPixel(xx.coerceIn(0, b.width - 1), yy.coerceIn(0, b.height - 1))
                if (Color.blue(c) > 150 && Color.red(c) < 110) blue++
            }
            log("text blue pixels $blue")
            assertTrue("text not rendered", blue > 150)
            log("note pixel " + rgb(px(b, 520f, 120f, W)))
            val r1 = s2.render(1, 900)!!
            TestUtil.shot(ctx, "e_editor_page2_rot", r1)
            assertTrue("rotated page should be landscape", r1.width > r1.height)
            val blank = s2.render(3, 400)!!
            val bc = blank.getPixel(200, blank.height / 2)
            assertTrue("blank page not white", Color.red(bc) > 245)
            TestUtil.shot(ctx, "e_editor_page3_dup", s2.render(2, 900)!!)
        } finally {
            s2.closeNow()
        }

        // تعديل وحذف التعليقات
        val n0 = notes.first { it.text == "تعليق للاختبار" }
        val f2 = File(dir, "notes2.pdf")
        com.naru.scanner.pdf.PdfEditor.editNote(out, f2, n0.page, n0.index, "اتعدل")
        assertTrue(com.naru.scanner.pdf.PdfEditor.readNotes(f2).any { it.text == "اتعدل" })
        val n1 = com.naru.scanner.pdf.PdfEditor.readNotes(f2).first { it.text == "اتعدل" }
        com.naru.scanner.pdf.PdfEditor.editNote(f2, f2, n1.page, n1.index, null)
        assertEquals(1, com.naru.scanner.pdf.PdfEditor.readNotes(f2).size)

        // فتحه تاني في المحرر وحفظه: التعليقات مابتتكررش
        val again = File(dir, "again.pdf")
        val back = com.naru.scanner.pdf.PdfEditor.readNotes(f2)
        val sz = PdfSession.open(f2).let { val x = it.allSizes(); it.closeNow(); x }
        val pg2 = sz.mapIndexed { i, z -> EPage(i + 1L, i, 0, z[0].toFloat(), z[1].toFloat()) }
        val it2 = back.map { n -> EItem(100L + n.index, n.page + 1L, ItemType.NOTE, n.x, n.y, color = n.color, comment = n.text) }
        com.naru.scanner.pdf.PdfEditor.apply(f2, again, EDoc(pg2, it2))
        assertEquals(1, com.naru.scanner.pdf.PdfEditor.readNotes(again).size)
        log("editor export OK")
    }


    /** ورقة A4 متصورة بموبايل مايل: لازم النسبة تطلع A4 مش ممطوطة. */
    @Test
    fun perspectiveAspectIsReal() {
        val W = 3000
        val H = 4000
        fun project(tiltDeg: Double, yawDeg: Double, fRel: Double): FloatArray {
            val diag = kotlin.math.hypot(W.toDouble(), H.toDouble())
            val f = fRel * diag
            val t = Math.toRadians(tiltDeg)
            val y = Math.toRadians(yawDeg)
            val pts = listOf(doubleArrayOf(-0.105, -0.1485), doubleArrayOf(0.105, -0.1485), doubleArrayOf(0.105, 0.1485), doubleArrayOf(-0.105, 0.1485))
            val out = FloatArray(8)
            pts.forEachIndexed { i, p ->
                // دوران حوالين x (ميل) ثم y
                val x1 = p[0]
                val y1 = p[1] * kotlin.math.cos(t)
                val z1 = p[1] * kotlin.math.sin(t)
                val x2 = x1 * kotlin.math.cos(y) + z1 * kotlin.math.sin(y)
                val z2 = -x1 * kotlin.math.sin(y) + z1 * kotlin.math.cos(y) + 0.42 * fRel / 0.6
                out[i * 2] = ((f * x2 / z2 + W / 2.0) / W).toFloat()
                out[i * 2 + 1] = ((f * y1 / z2 + H / 2.0) / H).toFloat()
            }
            return out
        }
        for ((tilt, yaw) in listOf(0.0 to 0.0, 25.0 to 0.0, 35.0 to 10.0, 15.0 to 25.0)) {
            val c = project(tilt, yaw, 0.6)
            val q = com.naru.scanner.scan.Quad(
                android.graphics.PointF(c[0], c[1]), android.graphics.PointF(c[2], c[3]),
                android.graphics.PointF(c[4], c[5]), android.graphics.PointF(c[6], c[7]),
            )
            val known = com.naru.scanner.scan.ScanProcessor.pageAspect(q, W, H, 0.6f)
            val guessed = com.naru.scanner.scan.ScanProcessor.pageAspect(q, W, H, 0f)
            val sideW = kotlin.math.max(kotlin.math.hypot((c[2] - c[0]) * W, (c[3] - c[1]) * H), kotlin.math.hypot((c[4] - c[6]) * W, (c[5] - c[7]) * H))
            val sideH = kotlin.math.max(kotlin.math.hypot((c[6] - c[0]) * W, (c[7] - c[1]) * H), kotlin.math.hypot((c[4] - c[2]) * W, (c[5] - c[3]) * H))
            log("tilt $tilt yaw $yaw naive %.3f known %.3f guessed %.3f".format(sideW / sideH, known, guessed))
            assertEquals(0.7071f, known, 0.01f)
            assertEquals(0.7071f, guessed, 0.03f)
        }
    }

    // ───────────── الأدوات الجديدة ─────────────

    private fun textPdf(name: String, vararg lines: String): File = TestUtil.textPdf(File(dir, name), 1, *lines)

    private fun texts(f: File): List<com.naru.scanner.pdf.TextPage> = PdfOps.open(f).use { d -> (0 until d.numberOfPages).map { com.naru.scanner.pdf.PdfText.page(d, it) } }

    /** كل بايتات الملف (بعد فك الضغط) ككلام: للتأكد إن المعلومة مش مستخبية في أي حتة. */
    private fun rawHas(f: File, needle: String): Boolean = PdfOps.open(f).use { d ->
        d.document.objects.any { o ->
            val st = o.`object` as? com.tom_roush.pdfbox.cos.COSStream ?: return@any false
            runCatching { st.createInputStream().use { String(it.readBytes(), Charsets.ISO_8859_1) } }.getOrDefault("").contains(needle)
        }
    }

    @Test
    fun textReadingAndSearch() {
        val f = textPdf("text.pdf", "عقد إيجار شقة سكنية", "Invoice number INV-0092 total 1500", "الطرف الأول أحمد محمد")
        val p = texts(f)
        log("text: " + p[0].text.replace('\n', '|'))
        assertTrue(p[0].text.contains("عقد إيجار شقة سكنية"))
        assertTrue(p[0].text.contains("INV-0092"))
        val hits = com.naru.scanner.pdf.PdfText.find(p, "ايجار")
        assertEquals(1, hits.size)
        assertEquals(1, hits[0].rects.size)
        val r = hits[0].rects[0]
        log("hit rect " + r.joinToString())
        assertTrue(r[0] > 60f && r[1] in 55f..90f && r[2] > 15f)
        assertEquals(1, com.naru.scanner.pdf.PdfText.find(p, "inv-0092").size)
        assertEquals(0, com.naru.scanner.pdf.PdfText.find(p, "مش موجود").size)
        val sug = com.naru.scanner.pdf.NameSuggest.suggest(p[0], true)
        log("suggest " + sug.names + " folder=" + sug.folder)
        assertEquals("عقود", sug.folder)
        assertTrue(sug.names.first().startsWith("عقد"))
    }

    @Test
    fun redactReallyRemovesText() = runBlocking {
        val f = textPdf("secret.pdf", "Public line stays here", "SECRET 4417 9000", "سطر عادي باقي")
        assertTrue(texts(f)[0].text.contains("SECRET"))
        val sz = PdfSession.open(f).let { val x = it.allSizes(); it.closeNow(); x }[0]
        val W = sz[0].toFloat(); val H = sz[1].toFloat()
        val line = com.naru.scanner.pdf.PdfText.find(texts(f), "SECRET 4417 9000")[0].rects[0]
        val box = EItem(5, 1, ItemType.WHITEOUT, line[0] - 4, line[1] - 3, line[2] + 8, line[3] + 6, fill = Color.BLACK, secure = true)
        // نص اتضاف في نفس الجلسة تحت المربع: لازم يتشال هو كمان
        val under = EItem(4, 1, ItemType.TEXT, line[0], line[1], 120f, 22f, text = "hidden", size = 12f)
        val out = File(dir, "redacted.pdf")
        com.naru.scanner.pdf.PdfEditor.apply(f, out, EDoc(listOf(EPage(1, 0, 0, W, H), EPage(2, 0, 90, W, H)), listOf(under, box)))
        val t = texts(out)
        log("redacted p1: " + t[0].text.replace('\n', '|'))
        assertFalse(t[0].text.contains("SECRET"))
        assertFalse(t[0].text.contains("4417"))
        assertTrue(t[0].text.contains("Public line stays here"))
        assertTrue(t[0].text.contains("سطر عادي"))
        // الصفحة التانية (نسخة من غير إخفاء) لسه زي ما هي: الإخفاء على الصفحة المطلوبة بس
        assertTrue(t[1].text.contains("SECRET"))
        // ملف صفحة واحدة: مفيش أي أثر في الملف كله
        val one = File(dir, "redacted1.pdf")
        com.naru.scanner.pdf.PdfEditor.apply(f, one, EDoc(listOf(EPage(1, 0, 90, W, H)), listOf(under, box)))
        val stripper = PdfOps.open(one).use { PDFTextStripper().getText(it) }
        assertFalse(stripper.contains("SECRET") || stripper.contains("4417"))
        assertFalse(rawHas(one, "SECRET"))
        shotPage(out, 0, "n01_redact")
        shotPage(one, 0, "n02_redact_rotated")
        val ses = PdfSession.open(out)
        val b = ses.render(0, 1190)!!
        val c = px(b, line[0] + line[2] / 2, line[1] + line[3] / 2, W)
        ses.closeNow()
        assertTrue("box not black", Color.red(c) < 40 && Color.green(c) < 40)
    }

    private fun rasterPdf(name: String, vararg lines: String): File {
        val src = textPdf("src_$name", *lines)
        val b = runBlocking { val s = PdfSession.open(src); val x = s.renderDpi(0, 200)!!; s.closeNow(); x }
        val img = TestUtil.saveJpeg(b, File(dir, "$name.jpg"), 90)
        val f = File(dir, name)
        PdfOps.imagesToPdf(ctx, listOf(Uri.fromFile(img)), f, PageFit.IMAGE, noop)
        return f
    }

    @Test
    fun ocrArabicEnglishAndSearchablePdf() = runBlocking {
        val f = rasterPdf("scan.pdf", "Purchase Contract Agreement", "Total amount 1500 dollars", "Naru Scanner reads text")
        assertEquals(0, texts(f)[0].letters)
        val out = File(dir, "searchable.pdf")
        val t0 = System.currentTimeMillis()
        val (n, w) = com.naru.scanner.pdf.PdfTools.searchable(ctx, f, f, null, out, com.naru.scanner.ocr.OcrLang.BOTH, noop)
        log("searchable pages=$n words=$w in ${System.currentTimeMillis() - t0}ms")
        assertEquals(1, n)
        val t = texts(out)[0]
        log("ocr: " + t.text.replace('\n', '|'))
        assertTrue(t.text.contains("Contract"))
        assertTrue(t.text.contains("1500"))
        val hit = com.naru.scanner.pdf.PdfText.find(listOf(t), "Contract")
        log("ocr hit " + hit[0].rects[0].joinToString())
        assertTrue(hit[0].rects[0][1] in 40f..110f)
        // الشكل مايتغيرش: نفس البكسلات قبل وبعد
        val a = PdfSession.open(f).let { val x = it.render(0, 600)!!; it.closeNow(); x }
        val b = PdfSession.open(out).let { val x = it.render(0, 600)!!; it.closeNow(); x }
        assertTrue("look changed", a.sameAs(b))

        // عربي: صورة مكتوبة بخط الموبايل (الحروف متشكّلة صح)
        val bmp = Bitmap.createBitmap(1654, 700, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val txt = TextBitmap.render("عقد إيجار شقة سكنية\nالطرف الأول أحمد محمد", Color.BLACK, 64f)
        android.graphics.Canvas(bmp).drawBitmap(txt, 300f, 200f, null)
        val img = TestUtil.saveJpeg(bmp, File(dir, "ar.jpg"), 92)
        val arPdf = File(dir, "ar.pdf")
        PdfOps.imagesToPdf(ctx, listOf(Uri.fromFile(img)), arPdf, PageFit.IMAGE, noop)
        val arOut = File(dir, "ar_search.pdf")
        com.naru.scanner.pdf.PdfTools.searchable(ctx, arPdf, arPdf, null, arOut, com.naru.scanner.ocr.OcrLang.BOTH, noop)
        val at = texts(arOut)[0]
        log("ocr ar: " + at.text.replace('\n', '|'))
        assertTrue(com.naru.scanner.pdf.PdfText.find(listOf(at), "ايجار").isNotEmpty())
        assertTrue(com.naru.scanner.pdf.PdfText.find(listOf(at), "محمد").isNotEmpty())
        // والمكتبات التانية بتقرا الكلمة بالترتيب الصح
        val std = PdfOps.open(arOut).use { PDFTextStripper().getText(it) }
        log("std stripper ar: " + std.trim().replace('\n', '|'))
        assertTrue("copy order", com.naru.scanner.pdf.PdfText.fold(std).contains("شقه سكنيه"))
    }

    @Test
    fun idCardAndPhotoSheets() = runBlocking {
        com.naru.scanner.scan.ScanSession.begin(ctx, com.naru.scanner.pdf.IdKind.CARD)
        com.naru.scanner.scan.ScanSession.clear(ctx)
        // البطاقة في صورة مايلة على مكتب
        for ((i, front) in listOf(true, false).withIndex()) {
            val photo = TestUtil.scenePhoto(TestUtil.card(front), 2250, 3000, floatArrayOf(0.12f, 0.36f, 0.87f, 0.34f, 0.90f, 0.68f, 0.10f, 0.67f))
            val f = File(com.naru.scanner.scan.ScanSession.dir(ctx), "id$i.jpg")
            TestUtil.saveJpeg(photo, f, 92)
            val p = com.naru.scanner.scan.ScanSession.addFile(ctx, f, null)
            log("card $i detected=${p.detected} rot=${p.rotation}")
            assertTrue("card $i not detected", p.detected)
        }
        val b = com.naru.scanner.scan.ScanProcessor.render(ctx, com.naru.scanner.scan.ScanSession.pages[0], 2400)!!
        log("card warp ${b.width}x${b.height}")
        assertEquals(1.586f, b.width.toFloat() / b.height, 0.02f)
        val pdf = com.naru.scanner.scan.ScanSession.saveIdPdf(ctx, "id-test") { }
        assertEquals(1, pages(pdf))
        shotPage(pdf, 0, "n03_idcard")
        // المقاس الحقيقي: 85.6 مم = 242.6 نقطة
        val slots = com.naru.scanner.pdf.PdfTools.cardSlots(com.naru.scanner.pdf.IdKind.CARD, 1f, listOf(true, true))
        assertEquals(242.6f, slots[0][2], 0.5f)
        assertEquals(153f, slots[0][3], 0.5f)
        pdf.delete()
        // قوة الفلتر: كل ما تزيد الصورة تبعد عن الأصل، وعند 70% نفس الفلتر العادي
        val ses = com.naru.scanner.scan.ScanSession
        val face = ses.pages[0]
        val filters = com.naru.scanner.scan.Filters
        for (flt in com.naru.scanner.settings.ScanFilter.entries.drop(1)) {
            fun at(v: Float): Bitmap { val x = b.copy(Bitmap.Config.ARGB_8888, true); filters.apply(x, flt, v); return x }
            fun diff(x: Bitmap, y: Bitmap): Double {
                var d = 0L; var n = 0
                for (yy in 0 until x.height step 23) for (xx in 0 until x.width step 23) { d += kotlin.math.abs(Color.green(x.getPixel(xx, yy)) - Color.green(y.getPixel(xx, yy))); n++ }
                return d.toDouble() / n
            }
            val low = diff(b, at(0.2f)); val mid = diff(b, at(0.7f)); val high = diff(b, at(1f))
            log("strength ${flt.name}: %.1f %.1f %.1f".format(low, mid, high))
            if (flt != com.naru.scanner.settings.ScanFilter.BW) assertTrue("${flt.name} strength", low < mid && mid < high)
        }
        // أبيض وأسود: على ورقة بيضا فيها خطوط بدرجات رمادي، القوة الأعلى بتمسك الخطوط الأفتح كمان
        val inks = listOf(0.2f, 0.7f, 1f).map { v ->
            val x = Bitmap.createBitmap(1200, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(240, 240, 240)) }
            val c = android.graphics.Canvas(x)
            for (i in 0 until 14) { val g = 40 + i * 12; c.drawRect(100f, 60f + i * 80, 1100f, 70f + i * 80, android.graphics.Paint().apply { color = Color.rgb(g, g, g) }) }
            filters.apply(x, com.naru.scanner.settings.ScanFilter.BW, v)
            (0 until 14).count { i -> Color.red(x.getPixel(600, 65 + i * 80)) < 128 }
        }
        log("bw lines $inks")
        assertTrue("BW strength $inks", inks[0] < inks[1] && inks[1] < inks[2])
        // مسح الوش وإضافة واحد جديد: الجديد بيرجع مكان الوش، والضهر مكانه
        val backId = ses.pages[1].id
        face.filter = com.naru.scanner.settings.ScanFilter.ENHANCED
        ses.pages[1].filter = com.naru.scanner.settings.ScanFilter.ENHANCED
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { ses.removeFace(face) }
        assertTrue(ses.frontMissing)
        assertEquals(backId, ses.pages.single().id)
        val again = File(ses.dir(ctx), "id_again.jpg")
        TestUtil.saveJpeg(TestUtil.scenePhoto(TestUtil.card(true), 2250, 3000, floatArrayOf(0.12f, 0.36f, 0.87f, 0.34f, 0.90f, 0.68f, 0.10f, 0.67f)), again, 92)
        ses.addFile(ctx, again, null)
        assertFalse(ses.frontMissing)
        assertEquals(2, ses.pages.size)
        assertEquals(backId, ses.pages[1].id)
        assertEquals(com.naru.scanner.settings.ScanFilter.ENHANCED, ses.pages[0].filter)
        // حفظ كصور
        val sheet = ses.saveIdSheet(ctx, "id-img") { }
        assertEquals(1, sheet.size)
        val two = ses.saveIdFaces(ctx, "id-img", listOf("الوش", "الضهر")) { }
        assertEquals(2, two.size)
        assertTrue(two.all { it.length() > 20_000 })
        val one = android.graphics.BitmapFactory.decodeFile(two[0].path)
        assertEquals(1.586f, one.width.toFloat() / one.height, 0.02f)
        // النسخة المجانية: العلامة في شريط تحت الكارت مش على بياناته
        try {
            Pro.testMode = false
            val free = android.graphics.BitmapFactory.decodeFile(ses.saveIdFaces(ctx, "id-img", listOf("الوش", "الضهر")) { }[0].path)
            assertTrue(free.height > one.height)
            TestUtil.shot(ctx, "n03b_face_free", Bitmap.createScaledBitmap(free, 900, 900 * free.height / free.width, true))
        } finally {
            Pro.testMode = true
        }
        com.naru.scanner.scan.ScanSession.begin(ctx, null)

        val imgs = (1..3).map { i -> Uri.fromFile(TestUtil.saveJpeg(TestUtil.page("P$i", Color.rgb(60 * i, 80, 160), w = if (i == 2) 1600 else 1000, h = 1300), File(dir, "ph$i.jpg"))) }
        val four = File(dir, "four.pdf")
        com.naru.scanner.pdf.PdfTools.photosOnA4(ctx, imgs, four, com.naru.scanner.pdf.PhotoGrid.FOUR, fill = false, repeat = false, progress = noop)
        assertEquals(1, pages(four))
        shotPage(four, 0, "n04_photos4")
        val pass = File(dir, "pass.pdf")
        com.naru.scanner.pdf.PdfTools.photosOnA4(ctx, imgs.take(1), pass, com.naru.scanner.pdf.PhotoGrid.P4X6, fill = true, repeat = true, progress = noop)
        assertEquals(1, pages(pass))
        shotPage(pass, 0, "n05_photos_passport")
        val big = File(dir, "p1015.pdf")
        com.naru.scanner.pdf.PdfTools.photosOnA4(ctx, imgs, big, com.naru.scanner.pdf.PhotoGrid.P10X15, fill = true, repeat = false, progress = noop)
        assertEquals(2, pages(big))
        shotPage(big, 0, "n06_photos_10x15")
    }

    /** كارت أبيض عليه صورة شخصية 4×6: القص لازم ياخد الكارت كله مش الصورة. */
    @Test
    fun cardWithPortrait() = runBlocking {
        val ses = com.naru.scanner.scan.ScanSession
        val card = Bitmap.createBitmap(1586, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(232, 236, 234)) }
        android.graphics.Canvas(card).apply {
            fun p(r: Int, g: Int, b: Int) = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(r, g, b) }
            drawRect(70f, 250f, 530f, 940f, p(205, 205, 200))
            drawOval(135f, 340f, 465f, 780f, p(195, 140, 120))
            drawArc(120f, 290f, 480f, 550f, 180f, 180f, true, p(34, 28, 30))
            for (i in 0 until 6) drawRect(650f, 300f + i * 95, 1480f - i * 70, 330f + i * 95, p(50, 50, 60))
        }
        val cloth = Color.rgb(44, 24, 44)
        fun place(w: Int, h: Int, c: FloatArray) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(cloth)
            val m = android.graphics.Matrix()
            m.setPolyToPoly(floatArrayOf(0f, 0f, 1586f, 0f, 1586f, 1000f, 0f, 1000f), 0, FloatArray(8) { c[it] * (if (it % 2 == 0) w else h) }, 0, 4)
            android.graphics.Canvas(this).drawBitmap(card, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        }
        val asp = com.naru.scanner.pdf.IdKind.CARD.aspect
        fun area(q: com.naru.scanner.scan.Quad) = com.naru.scanner.scan.CardEdges.area(q)
        // 1) من الكاميرا والكارت مالي الكادر تقريباً
        val shot = place(1500, 2000, floatArrayOf(0.03f, 0.29f, 0.97f, 0.28f, 0.98f, 0.73f, 0.02f, 0.735f))
        val gh = 0.88f * 0.75f / asp
        val guide = com.naru.scanner.scan.Quad(android.graphics.PointF(0.06f, (1 - gh) / 2), android.graphics.PointF(0.94f, (1 - gh) / 2), android.graphics.PointF(0.94f, (1 + gh) / 2), android.graphics.PointF(0.06f, (1 + gh) / 2))
        val q1 = com.naru.scanner.scan.DocDetector.findCard(shot, asp, guide) ?: guide
        log("portrait camera ${q1.points.joinToString { "%.3f,%.3f".format(it.x, it.y) }}")
        assertEquals(0.426f, area(q1), 0.05f)
        // 2) صورة من المعرض مقصوصة على الكارت أصلاً، وفيها خط مفرش تحت
        val tight = place(1100, 700, floatArrayOf(-0.01f, -0.01f, 1.01f, -0.01f, 1.01f, 0.985f, -0.01f, 0.955f))
        ses.begin(ctx, com.naru.scanner.pdf.IdKind.CARD)
        ses.clear(ctx)
        ses.begin(ctx, com.naru.scanner.pdf.IdKind.CARD)
        val page = ses.addFile(ctx, TestUtil.saveJpeg(tight, File(ses.dir(ctx), "tight.jpg"), 92), null)
        log("portrait tight ${page.quad.points.joinToString { "%.3f,%.3f".format(it.x, it.y) }}")
        assertTrue(area(page.quad) in 0.88f..0.975f)
        assertTrue(page.quad.bl.y < 0.956f)
        TestUtil.shot(ctx, "n03d_portrait", ses.preview(ctx, page, 1000, com.naru.scanner.settings.ScanFilter.ORIGINAL)!!)
        ses.clear(ctx)
        ses.begin(ctx, null)
    }

    /** اقتراح التصنيف: فاتورة وعقد بيتعرفوا، والباقي من غير اقتراح. */
    @Test
    fun categorySuggestion() {
        fun cat(vararg lines: String): String? {
            val f = TestUtil.textPdf(File(dir, "cat.pdf"), 1, *lines)
            return com.naru.scanner.pdf.NameSuggest.category(texts(f)[0])
        }
        assertEquals("@receipts", cat("شركة النور للتجارة", "فاتورة ضريبية رقم 1043", "الإجمالي 1500 ريال"))
        assertEquals("@receipts", cat("Blue Store", "RECEIPT", "Total 45.00"))
        assertEquals("@contracts", cat("عقد إيجار شقة سكنية", "الطرف الأول أحمد محمد"))
        assertEquals("@contracts", cat("Service Agreement", "between the two parties"))
        assertNull(cat("عرض سعر لتوريد أجهزة", "شروط العقد والفاتورة لاحقا"))
        assertNull(cat("ملزمة الفيزياء للصف الأول", "الحركة في خط مستقيم"))
        assertNull(cat("اجتماع منعقد يوم الأحد", "تم مناقشة عقدة المشروع"))
    }

    /** صفحة متصورة مكتوب فيها فاتورة: بيقترح، واختيار المستخدم هو اللي بيمشي. */
    @Test
    fun scanFolderChoice() = runBlocking {
        val meta = com.naru.scanner.data.FileMeta
        meta.addReady()
        val ses = com.naru.scanner.scan.ScanSession
        ses.begin(ctx, null)
        ses.clear(ctx)
        val page = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        android.graphics.Canvas(page).apply {
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 74f }
            drawText("Tax Invoice", 120f, 220f, p)
            p.textSize = 44f
            drawText("Blue Store Trading Company", 120f, 340f, p)
            drawText("Total amount 1500 dollars", 120f, 430f, p)
        }
        val f = TestUtil.saveJpeg(TestUtil.scenePhoto(page, 1800, 2400, floatArrayOf(0.1f, 0.1f, 0.9f, 0.1f, 0.9f, 0.9f, 0.1f, 0.9f), shadow = false), File(ses.dir(ctx), "inv.jpg"), 92)
        ses.addFile(ctx, f, null)
        assertNull(ses.folder)
        ses.guessFolder(ctx)
        log("scan folder guess ${ses.suggested}")
        assertEquals("@receipts", ses.folder)
        ses.pickFolder("@contracts")
        val pdf = ses.savePdf(ctx, "folder-choice") { }
        assertEquals("@contracts", meta.folder(pdf.name))
        ses.pickFolder(null)
        assertNull(ses.folder)
        pdf.delete()
        meta.forget(pdf.name)
        ses.clear(ctx)
    }

    /** المسودات: المسح بيتنقل من غير نسخ أو PDF، والتعديل بيرجع بكل عناصره. */
    @Test
    fun draftsRoundTrip() = runBlocking {
        val drafts = com.naru.scanner.data.Drafts
        drafts.list(ctx).forEach { drafts.delete(ctx, it.id) }
        val ses = com.naru.scanner.scan.ScanSession
        ses.begin(ctx, null)
        ses.clear(ctx)
        val shots = (0..1).map { i -> TestUtil.saveJpeg(TestUtil.scenePhoto(TestUtil.page("D$i", Color.rgb(40, 90, 160)), 1500, 2000, floatArrayOf(0.12f, 0.15f, 0.86f, 0.11f, 0.92f, 0.88f, 0.08f, 0.84f)), File(ses.dir(ctx), "d$i.jpg"), 90) }
        shots.forEach { ses.addFile(ctx, it, null) }
        val p0 = ses.pages[0]
        p0.filter = com.naru.scanner.settings.ScanFilter.GRAY
        p0.strength = 0.35f
        p0.rotation = 90
        val quad = p0.quad
        val pdfs = Library.list(ctx).size
        ses.saveDraft(ctx, "مسودة تجربة")
        assertTrue(ses.pages.isEmpty())
        assertTrue("photos moved, not copied", shots.none { it.exists() })
        assertEquals(pdfs, Library.list(ctx).size)
        val d = drafts.list(ctx).single()
        assertEquals("مسودة تجربة", d.name)
        assertEquals(2, d.pages)
        assertTrue(d.thumb.length() > 1000)
        assertTrue(ses.openDraft(ctx, d.id))
        assertFalse(ses.unsaved)
        val r0 = ses.pages[0]
        assertEquals(com.naru.scanner.settings.ScanFilter.GRAY, r0.filter)
        assertEquals(0.35f, r0.strength, 0.001f)
        assertEquals(90, r0.rotation)
        assertTrue(r0.quad.maxDelta(quad) < 0.0005f)
        // نمسح صفحة ونحفظ تاني: نفس المسودة، والصورة الزيادة بتتشال
        ses.pages.removeAt(1)
        assertTrue(ses.unsaved)
        ses.saveDraft(ctx, "مسودة تجربة")
        assertEquals(1, drafts.list(ctx).single().pages)
        assertEquals(1, d.dir.listFiles()!!.count { it.name.startsWith("p_") })
        assertTrue(ses.openDraft(ctx, d.id))
        val pdf = ses.savePdf(ctx, "from-draft") { }
        ses.finish(ctx)
        assertEquals(1, pages(pdf))
        assertTrue(drafts.list(ctx).isEmpty())
        pdf.delete()

        // تعديل PDF
        val src = textPdf("draft-src.pdf", "Original text")
        val bmp = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.argb(120, 200, 0, 0)) }
        val pg = listOf(com.naru.scanner.ui.editor.EPage(1, 0, 90, 595f, 842f), com.naru.scanner.ui.editor.EPage(2, -1, 0, 595f, 842f))
        val items = listOf(
            com.naru.scanner.ui.editor.EItem(3, 1, com.naru.scanner.ui.editor.ItemType.TEXT, 50f, 60f, 200f, 30f, text = "نص عربي\nسطر", bold = true, size = 18.5f),
            com.naru.scanner.ui.editor.EItem(4, 1, com.naru.scanner.ui.editor.ItemType.IMAGE, 10f, 20f, 60f, 40f, bitmap = bmp, lockRatio = true),
            com.naru.scanner.ui.editor.EItem(5, 2, com.naru.scanner.ui.editor.ItemType.SIGN, 10f, 20f, 60f, 40f, strokes = listOf(floatArrayOf(0f, 0.5f, 1f, 0.25f)), color = 0xFF123456.toInt()),
        )
        drafts.saveEdit(ctx, "dx", "تعديل", src, false, com.naru.scanner.ui.editor.EDoc(pg, items), 6, 1, null)
        val e = drafts.loadEdit(ctx, "dx")!!
        assertEquals(src.absolutePath, e.source.absolutePath)
        assertEquals(pg, e.doc.pages)
        assertEquals(6L, e.nextId)
        assertEquals(1, e.page)
        assertEquals(items[0], e.doc.items[0])
        assertEquals(items[1].copy(bitmap = null), e.doc.items[1].copy(bitmap = null))
        assertEquals(60, e.doc.items[1].bitmap!!.width)
        assertArrayEquals(items[2].strokes[0], e.doc.items[2].strokes[0], 0.0001f)
        assertEquals(items[2].color, e.doc.items[2].color)
        drafts.delete(ctx, "dx")
        assertTrue("original stays", src.exists())
    }

    /** كارت بإطار أبيض على مفرش غامق منقوش: بعد القص مايبانش أي حاجة من المفرش على الحواف. */
    @Test
    fun cardOnPatternedCloth() = runBlocking {
        val ses = com.naru.scanner.scan.ScanSession
        val photo = Bitmap.createBitmap(1500, 2000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(44, 24, 44)) }
        val c = android.graphics.Canvas(photo)
        val pink = android.graphics.Paint().apply { color = Color.rgb(170, 40, 105) }
        for (y in 0 until 2000 step 46) for (x in 0 until 1500 step 62) c.drawRect(x + (y / 46 % 2) * 26f, y.toFloat(), x + (y / 46 % 2) * 26f + 34f, y + 17f, pink)
        val card = Bitmap.createBitmap(1586, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(232, 236, 234)) }
        android.graphics.Canvas(card).apply {
            drawRect(26f, 560f, 1560f, 940f, android.graphics.Paint().apply { color = Color.rgb(20, 95, 170) })
            drawText("SAMPLE CARD", 700f, 300f, android.graphics.Paint().apply { color = Color.rgb(40, 40, 90); textSize = 110f })
        }
        val m = android.graphics.Matrix()
        m.setPolyToPoly(floatArrayOf(0f, 0f, 1586f, 0f, 1586f, 1000f, 0f, 1000f), 0, floatArrayOf(190f, 640f, 1290f, 600f, 1330f, 1310f, 160f, 1345f), 0, 4)
        c.drawBitmap(card, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG))
        ses.begin(ctx, com.naru.scanner.pdf.IdKind.CARD)
        ses.clear(ctx)
        ses.begin(ctx, com.naru.scanner.pdf.IdKind.CARD)
        val f = TestUtil.saveJpeg(photo, File(ses.dir(ctx), "cloth.jpg"), 90)
        val page = ses.addFile(ctx, f, null)
        assertTrue("found", page.detected)
        val b = ses.preview(ctx, page, 1400, com.naru.scanner.settings.ScanFilter.ORIGINAL)!!
        TestUtil.shot(ctx, "n03c_cloth", b)
        var bad = 0
        fun check(x: Int, y: Int) { val p = b.getPixel(x, y); if (Color.green(p) < 70) bad++ }
        for (i in 8..92) {
            val x = b.width * i / 100; val y = b.height * i / 100
            check(x, 3); check(x, b.height - 4); check(3, y); check(b.width - 4, y)
        }
        log("cloth ${b.width}x${b.height} bad=$bad quad=${page.quad.points.joinToString { "%.3f,%.3f".format(it.x, it.y) }}")
        assertEquals(0, bad)
        assertEquals(1.586f, b.width.toFloat() / b.height, 0.03f)
        ses.begin(ctx, null)
    }

    @Test
    fun removeShadowsCleansScans() {
        val page = TestUtil.page("Shadow", Color.rgb(30, 58, 138))
        val c = android.graphics.Canvas(page)
        val p = android.graphics.Paint()
        p.shader = android.graphics.LinearGradient(0f, 0f, 1240f, 1754f, Color.argb(0, 0, 0, 0), Color.argb(120, 0, 0, 0), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 1240f, 1754f, p)
        val img = TestUtil.saveJpeg(page, File(dir, "sh.jpg"))
        val f = File(dir, "sh.pdf")
        PdfOps.imagesToPdf(ctx, listOf(Uri.fromFile(img)), f, PageFit.IMAGE, noop)
        val out = File(dir, "sh_out.pdf")
        assertEquals(1, com.naru.scanner.pdf.PdfTools.removeShadows(f, null, out, com.naru.scanner.settings.ScanFilter.ENHANCED, progress = noop))
        shotPage(f, 0, "n07_shadow_before")
        val pv = com.naru.scanner.pdf.PdfTools.scanPreview(f, null, 1000)!!
        assertTrue("preview ${pv.width}x${pv.height}", maxOf(pv.width, pv.height) in 998..1000)
        assertNull(com.naru.scanner.pdf.PdfTools.scanPreview(textPdf("plain2.pdf", "Only text"), null, 1000))
        shotPage(out, 0, "n08_shadow_after")
        fun corner(x: File) = runBlocking { val s = PdfSession.open(x); val b = s.render(0, 600)!!; s.closeNow(); Color.green(b.getPixel(590, 840)) }
        log("shadow corner ${corner(f)} -> ${corner(out)}")
        assertTrue(corner(out) > corner(f) + 40)
        // ملف نص بس: مايتلمسش
        assertEquals(0, com.naru.scanner.pdf.PdfTools.removeShadows(textPdf("plain.pdf", "Only text"), null, File(dir, "x.pdf"), com.naru.scanner.settings.ScanFilter.ENHANCED, progress = noop))
    }

    @Test
    fun formFillArabicAndLatin() {
        val f = TestUtil.formPdf(File(dir, "form.pdf"))
        val info = com.naru.scanner.pdf.PdfForms.read(f)
        log("fields " + info.fields.joinToString { it.name + "@" + it.rect.joinToString() })
        assertEquals(2, info.fields.size)
        assertEquals(118f, info.fields[0].rect[1], 1f)
        val out = File(dir, "form_out.pdf")
        com.naru.scanner.pdf.PdfForms.fill(f, null, out, mapOf("Full name" to "عمر خالد", "City" to "Riyadh"))
        shotPage(out, 0, "n09_form")
        assertTrue(texts(out)[0].text.contains("Riyadh"))
        val b = runBlocking { val s = PdfSession.open(out); val x = s.render(0, 1190)!!; s.closeNow(); x }
        var ink = 0
        for (y in 236 until 284) for (x in 400 until 900) if (Color.red(b.getPixel(x, y)) < 110) ink++
        log("arabic field ink $ink")
        assertTrue("arabic value missing", ink > 80)
    }

    @Test
    fun vaultTrashAndMeta() {
        val meta = com.naru.scanner.data.FileMeta
        val f = Library.newFile(ctx, "ملف سري")
        textPdf("v.pdf", "Vault content").copyTo(f, true)
        val bytes = f.readBytes()
        meta.setFolder(listOf(f.name), "عقود")
        meta.setProgress(f.name, 2, 9)
        assertEquals("عقود", meta.label(meta.folder(f.name)!!))
        val ren = Library.rename(ctx, f, "ملف سري جديد")!!
        assertEquals("عقود", meta.label(meta.folder(ren.name)!!))
        assertEquals(2, meta.progress(ren.name)!!.page)

        // السلة
        val trash = com.naru.scanner.data.Trash
        assertTrue(trash.put(ctx, ren))
        assertFalse(ren.exists())
        val item = trash.list(ctx).first { it.name == ren.name }
        assertEquals(30, item.daysLeft())
        val back = trash.restore(ctx, item)!!
        assertArrayEquals(bytes, back.readBytes())
        assertEquals("عقود", meta.label(meta.folder(back.name)!!))

        // الخزنة
        val vault = com.naru.scanner.data.Vault
        vault.setPin(ctx, "2580")
        assertTrue(vault.add(ctx, back))
        assertFalse(back.exists())
        assertEquals(null, meta.folder(back.name))
        val enc = File(ctx.noBackupFilesDir, "vault").listFiles()!!.filter { it.name.endsWith(".nrv") }
        assertTrue(enc.isNotEmpty())
        assertTrue("plain text inside vault file", enc.none { String(it.readBytes(), Charsets.ISO_8859_1).contains("%PDF") })
        vault.lock(ctx)
        assertTrue(vault.list(ctx).isEmpty())
        assertFalse(vault.tryPin(ctx, "0000"))
        assertTrue(vault.tryPin(ctx, "2580"))
        val v = vault.list(ctx).first { it.name == back.name }
        val open = vault.open(ctx, v)
        assertTrue(Library.isViewOnly(ctx, open))
        assertArrayEquals(bytes, open.readBytes())
        val restored = vault.takeOut(ctx, v)
        assertArrayEquals(bytes, restored.readBytes())
        assertTrue(vault.list(ctx).none { it.id == v.id })
        restored.delete()
        vault.lock(ctx)
        ctx.getSharedPreferences("naru_vault", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        meta.deleteFolder("عقود")
        log("vault + trash OK")
    }
}

private object BitmapFactoryCompat {
    fun decode(f: File): Bitmap = android.graphics.BitmapFactory.decodeFile(f.absolutePath)
}
