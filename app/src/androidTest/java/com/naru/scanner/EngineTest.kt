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

}

private object BitmapFactoryCompat {
    fun decode(f: File): Bitmap = android.graphics.BitmapFactory.decodeFile(f.absolutePath)
}
