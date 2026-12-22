package com.naru.scanner

import android.Manifest
import android.graphics.Color
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.naru.scanner.TestUtil.log
import com.naru.scanner.data.Library
import com.naru.scanner.pro.Pro
import androidx.compose.ui.test.longClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import com.naru.scanner.pdf.PageFit
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.scan.ScanSession
import com.naru.scanner.settings.DarkMode
import com.naru.scanner.settings.Lang
import com.naru.scanner.settings.Palette
import com.naru.scanner.settings.Prefs
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** جولة على الشاشات: بتاخد صورة لكل شاشة عشان نراجع الشكل (عربي وإنجليزي وثيمات). */
@RunWith(AndroidJUnit4::class)
class UiTour {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val inst = InstrumentationRegistry.getInstrumentation()

    private fun seed() {
        Library.dir(ctx).listFiles()?.forEach { it.delete() }
        val tmp = File(ctx.cacheDir, "seed").apply { deleteRecursively(); mkdirs() }
        fun doc(name: String, accent: Int, n: Int): File {
            val uris = (1..n).map { i ->
                Uri.fromFile(TestUtil.saveJpeg(TestUtil.page(name, accent, n = i), File(tmp, "$name-$i.jpg")))
            }
            val f = Library.newFile(ctx, name)
            PdfOps.imagesToPdf(ctx, uris, f, PageFit.IMAGE) { _, _ -> }
            return f
        }
        val physics = doc("ملزمة فيزياء", Color.rgb(46, 125, 50), 5)
        doc("فاتورة كهرباء", Color.rgb(30, 58, 138), 1)
        val bank = doc("كشف حساب", Color.rgb(120, 60, 160), 2)
        PdfOps.protect(bank, null, bank, "1234", "")
        doc("عقد إيجار", Color.rgb(232, 93, 4), 3)
        physics.setLastModified(System.currentTimeMillis() - 86_400_000L)
    }

    private fun seedScan() = runBlocking {
        ScanSession.clear(ctx)
        val corners = listOf(
            floatArrayOf(0.12f, 0.15f, 0.86f, 0.11f, 0.92f, 0.88f, 0.08f, 0.84f),
            floatArrayOf(0.20f, 0.08f, 0.95f, 0.22f, 0.80f, 0.95f, 0.05f, 0.80f),
        )
        corners.forEachIndexed { i, c ->
            val page = TestUtil.page(if (i == 0) "عرض سعر" else "Receipt", if (i == 0) Color.rgb(232, 93, 4) else Color.rgb(30, 58, 138), w = 1654, h = 2339)
            val f = File(ScanSession.dir(ctx), "seed$i.jpg")
            TestUtil.saveJpeg(TestUtil.scenePhoto(page, 2250, 3000, c), f, 92)
            ScanSession.addFile(ctx, f, null)
        }
    }

    private fun pause(ms: Long = 1200) {
        compose.waitForIdle()
        Thread.sleep(ms)
        // delay() جوه الشاشات بيمشي بساعة الاختبار مش بالساعة الحقيقية
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
        Thread.sleep(150)
        compose.waitForIdle()
    }

    private fun back() {
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        pause(800)
    }

    private fun tap(text: String) {
        val merged = compose.onAllNodesWithText(text).fetchSemanticsNodes().size
        val node = if (merged == 1) compose.onNodeWithText(text) else compose.onNode(hasText(text), true)
        runCatching { node.performScrollTo() }
        node.performClick()
        pause(700)
    }

    /** يفتح أداة من شبكة الأدوات (بعد ما ينزل لها لو مش ظاهرة). */
    private fun tool(title: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(title))
        pause(400)
        // الكارت ممكن يقف ورا الشريط اللي تحت: نرفعه شوية
        val y = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.center.y
        val h = ctx.resources.displayMetrics.heightPixels
        if (y > h * 0.7f) {
            compose.onNode(hasScrollAction()).performTouchInput { swipe(Offset(width * 0.5f, height * 0.6f), Offset(width * 0.5f, height * 0.35f), 600) }
            pause(500)
        }
        compose.onNodeWithText(title).performClick()
        pause()
    }

    private fun canvas(block: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag("editorCanvas").performTouchInput(block)
        pause(900)
    }

    private fun shot(name: String) {
        pause()
        TestUtil.screen(ctx, name)
        log("shot $name")
    }

    private fun longPress(tag: String) {
        compose.onNodeWithTag(tag).performTouchInput { longClick() }
        pause(800)
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun tour() {
        // أول الجولة بالنسخة المجانية (علامة + إعلانات + PRO)
        Pro.testMode = false
        runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { ScanSession.begin(ctx, null) } }
        com.naru.scanner.data.FileMeta.folders().forEach { com.naru.scanner.data.FileMeta.deleteFolder(it) }
        com.naru.scanner.data.FileMeta.addReady()
        com.naru.scanner.data.Drafts.list(ctx).forEach { com.naru.scanner.data.Drafts.delete(ctx, it.id) }
        seed()
        inst.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.CAMERA)
        Prefs.lang = Lang.AR
        Prefs.palette = Palette.NARU
        Prefs.darkMode = DarkMode.DARK
        Prefs.grid = false
        ActivityScenario.launch(MainActivity::class.java).use {
          try {
            shot("u01_home")
            tap("المستندات")
            shot("u02_docs")
            compose.onNodeWithContentDescription("شبكة").performClick()
            shot("u03_docs_grid")
            compose.onNodeWithContentDescription("قائمة").performClick()
            tap("الأدوات")
            shot("u04_tools")
            tap("الإعدادات")
            shot("u05_settings")
            tap("محيط")
            shot("u06_theme_ocean")
            tap("فاتح")
            shot("u07_theme_light")
            tap("غامق")
            tap("نارو")
            tap("الرئيسية")

            // النسخة المجانية: زرار PRO وشاشة الاشتراك
            compose.onNodeWithTag("homePro").performClick()
            shot("p01_paywall")
            back()

            // تحديد أكتر من ملف (دوسة مطوّلة)
            tap("المستندات")
            longPress("doc:فاتورة كهرباء.pdf")
            compose.onNodeWithTag("doc:عقد إيجار.pdf").performClick()
            shot("s01_multi_select")
            assertEquals(1, count("2 محدد"))
            compose.onNodeWithTag("selectAll").performClick()
            shot("s02_select_all")
            assertEquals(1, count("4 محدد"))
            back()
            assertEquals(0, count("4 محدد"))
            compose.onNodeWithContentDescription("شبكة").performClick()
            longPress("doc:كشف حساب.pdf")
            shot("s03_grid_select")
            compose.onNodeWithTag("deleteSelected").performClick()
            shot("s04_delete_confirm")
            tap("إلغاء")
            back()
            compose.onNodeWithContentDescription("قائمة").performClick()
            assertEquals(4, Library.list(ctx).size)
            tap("الرئيسية")
            // باقي الجولة (المحرر بالأدوات المتقدمة) كـ Pro
            Pro.testMode = true
            pause()

            // العارض: زوم وسحب في كل الاتجاهات
            tap("المستندات")
            compose.onAllNodesWithText("عقد إيجار")[0].performClick()
            shot("v01_viewer")
            compose.onNodeWithTag("viewerPages").performTouchInput {
                pinch(Offset(width * 0.44f, height * 0.4f), Offset(width * 0.2f, height * 0.4f), Offset(width * 0.56f, height * 0.4f), Offset(width * 0.8f, height * 0.4f), 700)
            }
            pause()
            compose.onNodeWithTag("viewerPages").performTouchInput { swipe(Offset(width * 0.5f, height * 0.85f), Offset(width * 0.3f, height * 0.15f), 500) }
            shot("v02_viewer_zoom_pan")
            compose.onNodeWithTag("viewerPages").performTouchInput { swipe(Offset(width * 0.5f, height * 0.1f), Offset(width * 0.55f, height * 0.9f), 400) }
            pause()
            compose.onNodeWithTag("viewerPages").performTouchInput { swipe(Offset(width * 0.5f, height * 0.1f), Offset(width * 0.55f, height * 0.9f), 400) }
            shot("v03_viewer_zoom_top")
            compose.onNodeWithTag("viewerPages").performTouchInput { doubleClick(center) }
            pause()

            // المحرر
            tap("تعديل")
            shot("e01_editor")
            tap("أشكال")
            canvas { swipe(Offset(width * 0.25f, height * 0.30f), Offset(width * 0.62f, height * 0.46f), 450) }
            shot("e02_shape")
            tap("قلم")
            canvas {
                down(Offset(width * 0.22f, height * 0.62f))
                moveTo(Offset(width * 0.30f, height * 0.56f)); moveTo(Offset(width * 0.38f, height * 0.64f))
                moveTo(Offset(width * 0.46f, height * 0.56f)); moveTo(Offset(width * 0.54f, height * 0.64f))
                up()
            }
            shot("e03_pen")
            tap("تظليل")
            canvas { swipe(Offset(width * 0.18f, height * 0.22f), Offset(width * 0.80f, height * 0.225f), 450) }
            shot("e04_mark")
            tap("تعليق")
            canvas { click(Offset(width * 0.82f, height * 0.14f)) }
            pause()
            compose.onAllNodes(hasSetTextAction())[0].performTextInput("راجع الرقم ده")
            tap("تم")
            shot("e05_note")
            tap("نص")
            canvas { click(Offset(width * 0.5f, height * 0.76f)) }
            pause()
            compose.onAllNodes(hasSetTextAction())[0].performTextInput("الإجمالي: 1500 ريال")
            tap("تم")
            shot("e06_text")
            tap("نارو سانس")
            shot("e07_font_picker")
            tap("رقعة")
            tap("تم")
            shot("e08_text_ruqaa")
            tap("توقيع")
            compose.onNodeWithTag("signPad").performTouchInput {
                down(Offset(width * 0.15f, height * 0.65f))
                moveTo(Offset(width * 0.30f, height * 0.25f)); moveTo(Offset(width * 0.42f, height * 0.70f))
                moveTo(Offset(width * 0.58f, height * 0.30f)); moveTo(Offset(width * 0.80f, height * 0.60f))
                up()
            }
            shot("e09_signature_sheet")
            tap("تم")
            shot("e10_signature_placed")
            tap("الصفحات")
            shot("e11_pages")
            tap("لف يمين")
            shot("e12_rotated")
            tap("لف شمال")
            // مسودة: التعديلات لوحدها بتتحفظ من غير ملف جديد، ونكمّل منها
            val filesBefore = Library.list(ctx).size
            tap("حفظ")
            shot("d01_save_menu")
            tap("حفظ كمسودة")
            pause(2500)
            assertEquals(filesBefore, Library.list(ctx).size)
            assertEquals(1, com.naru.scanner.data.Drafts.list(ctx).size)
            back()
            tap("المستندات")
            tag("drafts")
            pause(1200)
            shot("d02_drafts")
            tag("draft:" + com.naru.scanner.data.Drafts.list(ctx)[0].name)
            pause(2500)
            shot("d03_draft_open")
            tap("حفظ")
            tap("نسخة جديدة")
            pause(5000)
            shot("e13_saved_viewer")
            assertEquals(0, com.naru.scanner.data.Drafts.list(ctx).size)
            back()

            // الماسح
            seedScan()
            compose.onNodeWithContentDescription("مسح").performClick()
            shot("u11_camera")
            compose.onNodeWithText("2").performClick()
            shot("u12_review_grid")
            // ترتيب: نسحب أول صفحة مكان التانية
            compose.onNodeWithTag("pagesGrid").performTouchInput {
                down(Offset(width * 0.18f, height * 0.16f))
                advanceEventTime(900)
                moveTo(Offset(width * 0.35f, height * 0.17f))
                moveTo(Offset(width * 0.52f, height * 0.18f))
                moveTo(Offset(width * 0.55f, height * 0.18f))
                up()
            }
            shot("u12a_review_reordered")
            log("order after drag: " + ScanSession.pages.joinToString { it.file.name })
            org.junit.Assert.assertEquals("drag reorder failed", "seed1.jpg", ScanSession.pages[0].file.name)
            // تغيير اسم الملف
            compose.onAllNodes(hasText("مسح", substring = true))[0].performClick()
            pause()
            compose.onNode(hasSetTextAction()).performTextReplacement("فاتورة المورد")
            tap("تم")
            compose.onNodeWithTag("pagesGrid").performTouchInput { click(Offset(width * 0.18f, height * 0.16f)) }
            shot("u12b_review_page")
            compose.onAllNodesWithTag("reviewPage")[0].performTouchInput {
                pinch(Offset(width * 0.44f, height * 0.5f), Offset(width * 0.1f, height * 0.5f), Offset(width * 0.56f, height * 0.5f), Offset(width * 0.9f, height * 0.5f), 600)
            }
            pause()
            compose.onAllNodesWithTag("reviewPage")[0].performTouchInput { swipe(Offset(width * 0.3f, height * 0.3f), Offset(width * 0.7f, height * 0.8f), 400) }
            shot("u12c_review_zoom")
            compose.onAllNodesWithTag("reviewPage")[0].performTouchInput { doubleClick(center) }
            pause()
            tap("مستند")
            shot("u13_review_document")
            compose.onNodeWithTag("strength").performTouchInput { click(Offset(width * 0.9f, height * 0.5f)) }
            shot("u13b_review_weak")
            tap("قص")
            shot("u14_crop")
            tap("تم")
            tap("محسّن")
            // مسودة المسح: الصور بتتنقل من غير PDF، وبتفتح بنفس الترتيب والاسم
            val pdfs = Library.list(ctx).size
            tag("scanSave")
            shot("d04_scan_save_menu")
            tap("حفظ كمسودة")
            pause(2500)
            assertEquals(0, ScanSession.pages.size)
            assertEquals(pdfs, Library.list(ctx).size)
            shot("d05_scan_draft")
            tag("draft:فاتورة المورد")
            pause(2500)
            shot("d06_scan_draft_open")
            assertEquals(2, ScanSession.pages.size)
            tag("scanSave")
            tag("cat:@receipts")
            shot("d08_category")
            tap("ملف PDF")
            pause(9000)
            assertEquals("@receipts", com.naru.scanner.data.FileMeta.folder("فاتورة المورد.pdf"))
            shot("u15_scan_saved")
            assertEquals(0, com.naru.scanner.data.Drafts.list(ctx).size)
            compose.onAllNodesWithText("فاتورة المورد")[0].assertExists()
            back()
            shot("d07_drafts_empty")
            tag("drafts")

            // الأدوات
            tap("الأدوات")
            tool("استخراج الصور")
            tap("ملزمة فيزياء")
            shot("u16_extract_options")
            tap("استخرج الصور")
            pause(4000)
            shot("u17_extract_done")
            back()
            tool("دمج ملفات")
            tap("ملزمة فيزياء")
            tap("فاتورة كهرباء")
            tap("التالي (2)")
            shot("u18_merge")
            back()

            // إنجليزي + ثيم فاتح
            Prefs.lang = Lang.EN
            pause()
            tap("Home")
            shot("u20_home_en")
            tap("Tools")
            shot("u21_tools_en")
            tap("Settings")
            shot("u22_settings_en")
            Prefs.darkMode = DarkMode.LIGHT
            Prefs.palette = Palette.SAKURA
            tap("Home")
            shot("u23_home_light_sakura")
            Prefs.palette = Palette.JADE
            tap("Files")
            shot("u24_docs_light_jade")
          } catch (t: Throwable) {
            TestUtil.screen(ctx, "zz_failure")
            throw t
          }
        }
        Prefs.lang = Lang.SYSTEM
        Prefs.darkMode = DarkMode.SYSTEM
        Prefs.palette = Palette.NARU
    }

    private fun desc(d: String) {
        compose.onAllNodesWithContentDescription(d)[0].performClick()
        pause(800)
    }

    /** يرجع لحد ما الشريط الرئيسي يظهر. */
    private fun home() {
        var n = 0
        while (count("الأدوات") == 0 && n++ < 5) back()
    }

    /** يفتح مستند من القائمة (بعد ما ينزل له). */
    private fun doc(name: String): androidx.compose.ui.test.SemanticsNodeInteraction {
        compose.onNodeWithTag("docsList").performScrollToNode(androidx.compose.ui.test.hasTestTag("doc:$name"))
        pause(300)
        val h = ctx.resources.displayMetrics.heightPixels
        if (compose.onNodeWithTag("doc:$name").fetchSemanticsNode().boundsInRoot.center.y > h * 0.7f) {
            compose.onNodeWithTag("docsList").performTouchInput { swipe(Offset(width * 0.5f, height * 0.6f), Offset(width * 0.5f, height * 0.35f), 600) }
            pause(400)
        }
        return compose.onNodeWithTag("doc:$name")
    }

    private fun tag(t: String) {
        runCatching { compose.onNodeWithTag(t).performScrollTo() }
        compose.onNodeWithTag(t).performClick()
        pause(800)
    }

    /** ينزل جوه لوحة لحد ما الكلمة تبان ويدوس عليها. */
    private fun sheetTap(text: String) {
        val n = compose.onAllNodesWithText(text)[0]
        runCatching { n.performScrollTo() }
        pause(300)
        n.performClick()
        pause()
    }

    @Test
    fun newFeatures() {
        Pro.testMode = true
        com.naru.scanner.data.Vault.secureScreen = false
        ctx.getSharedPreferences("naru_vault", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        File(ctx.noBackupFilesDir, "vault").deleteRecursively()
        com.naru.scanner.data.Trash.empty(ctx)
        seed()
        val contract = TestUtil.textPdf(
            Library.newFile(ctx, "scan 0042"), 8,
            "عقد إيجار شقة سكنية", "تاريخ العقد: 15/03/2026", "Contract No: 2026-17 total 1500 SAR", "الطرف الأول أحمد محمد", "الطرف الثاني شركة النور", "مدة العقد سنة واحدة",
        )
        TestUtil.formPdf(Library.newFile(ctx, "Application form")).setLastModified(System.currentTimeMillis() - 7_200_000L)
        com.naru.scanner.data.FileMeta.addReady()
        com.naru.scanner.data.FileMeta.setFolder(listOf("فاتورة كهرباء.pdf"), "فواتير")
        assertEquals(listOf("فواتير", "عقود", "بطاقات", "ملاحظات"), com.naru.scanner.data.FileMeta.folders().map { com.naru.scanner.data.FileMeta.label(it) })
        com.naru.scanner.data.FileMeta.setProgress("ملزمة فيزياء.pdf", 2, 5)
        inst.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.CAMERA)
        Prefs.lang = Lang.AR
        Prefs.palette = Palette.NARU
        Prefs.darkMode = DarkMode.DARK
        Prefs.grid = false
        Prefs.homeList = false
        Prefs.night = false
        // البطاقة: وش وضهر متصورين
        runBlocking {
            ScanSession.begin(ctx, com.naru.scanner.pdf.IdKind.CARD)
            ScanSession.clear(ctx)
            listOf(true, false).forEachIndexed { i, front ->
                val f = File(ScanSession.dir(ctx), "id$i.jpg")
                TestUtil.saveJpeg(TestUtil.scenePhoto(TestUtil.card(front), 2250, 3000, floatArrayOf(0.12f, 0.36f, 0.87f, 0.34f, 0.90f, 0.68f, 0.10f, 0.67f)), f, 92)
                ScanSession.addFile(ctx, f, null)
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
          try {
            shot("x01_home")
            desc("كروت")
            compose.onAllNodes(hasScrollAction())[0].performTouchInput { swipe(Offset(width * 0.5f, height * 0.75f), Offset(width * 0.5f, height * 0.35f), 400) }
            shot("x02_home_cards")
            Prefs.homeList = false
            pause()
            tap("المستندات")
            shot("x03_files_cards")
            compose.onAllNodesWithText("فواتير")[0].performClick()
            shot("x04_folder")
            assertEquals(1, compose.onAllNodesWithTag("doc:فاتورة كهرباء.pdf").fetchSemanticsNodes().size)
            assertEquals(0, compose.onAllNodesWithTag("doc:عقد إيجار.pdf").fetchSemanticsNodes().size)
            compose.onAllNodesWithText("الكل")[0].performClick()
            pause()

            // العارض
            compose.onNodeWithTag("doc:scan 0042.pdf").performClick()
            shot("x05_viewer")
            tap("المزيد")
            shot("x06_tools_sheet")
            compose.onNodeWithTag("toolsSheet").performTouchInput { swipe(Offset(width * 0.5f, height * 0.8f), Offset(width * 0.5f, height * 0.2f), 400) }
            shot("x07_tools_sheet_2")
            back()
            tap("تصدير")
            shot("x08_export")
            back()
            desc("الصفحة اللي بعد"); desc("الصفحة اللي بعد")
            assertEquals(1, count("3 / 8"))
            desc("علامة مرجعية")
            tag("pagePill")
            shot("x09_pages")
            tag("page0")
            assertEquals(1, count("1 / 8"))
            desc("بحث في الملف")
            compose.onNodeWithTag("searchField").performTextInput("ايجار")
            pause(1500)
            shot("x10_search")
            assertEquals(1, count("1 / 1"))
            compose.onNodeWithTag("searchField").performTextReplacement("صفحة رقم")
            pause(1500)
            assertEquals(1, count("1 / 7"))
            desc("النتيجة اللي بعدها")
            assertEquals(1, count("2 / 7"))
            shot("x11_search_next")
            desc("رجوع")
            desc("وضع ليلي")
            shot("x12_night")
            desc("وضع ليلي")

            // النص والاسم
            tap("المزيد")
            sheetTap("استخراج النص")
            pause(1500)
            shot("x13_text")
            back()
            tap("المزيد")
            sheetTap("اقتراح اسم وفولدر")
            pause(1500)
            shot("x14_suggest")
            tap("حفظ")
            pause(1500)
            shot("x15_renamed")
            val renamed = Library.list(ctx).map { it.name }
            log("files after suggest: $renamed")
            assertEquals(false, "scan 0042.pdf" in renamed)

            // الإخفاء النهائي
            tap("المزيد")
            sheetTap("إخفاء نهائي")
            pause(1200)
            canvas { swipe(Offset(width * 0.18f, height * 0.20f), Offset(width * 0.86f, height * 0.245f), 450) }
            shot("x16_redact")
            tap("حفظ")
            shot("x17_redact_save")
            tap("نسخة جديدة")
            pause(5000)
            shot("x18_redacted")
            home()

            // النموذج (رجعنا لتبويب المستندات)
            doc("Application form.pdf").performClick()
            pause()
            tap("المزيد")
            sheetTap("ملء نموذج")
            pause(1500)
            compose.onAllNodes(hasSetTextAction())[0].performTextInput("عمر خالد")
            compose.onAllNodes(hasSetTextAction())[1].performTextInput("Riyadh")
            pause()
            shot("x19_form")
            tap("احفظ النموذج")
            pause(2500)
            shot("x20_form_saved")
            home()

            // السلة
            doc("عقد إيجار.pdf").performTouchInput { longClick() }
            pause(800)
            shot("x21_selection")
            tag("deleteSelected")
            tag("confirm")
            pause(1500)
            tap("الأدوات")
            shot("x22_tools")
            tool("سلة المحذوفات")
            shot("x23_trash")
            desc("استرجاع")
            assertEquals(true, Library.list(ctx).any { it.name == "عقد إيجار.pdf" })
            back()

            // الخزنة
            tool("الخزنة")
            shot("x24_vault_pin")
            repeat(2) { "2580".forEach { c -> tag("pin$c") }; tag("pin>") }
            pause(1500)
            shot("x25_vault_empty")
            tap("إضافة ملف")
            tap("فاتورة كهرباء")
            tap("التالي (1)")
            pause(3000)
            shot("x26_vault_files")
            assertEquals(false, Library.list(ctx).any { it.name == "فاتورة كهرباء.pdf" })
            tag("vault:فاتورة كهرباء.pdf")
            pause(1500)
            shot("x27_vault_open")
            home()

            // البطاقة
            tool("بطاقة ID")
            shot("x28_id_camera")
            compose.onAllNodesWithText("2")[0].performClick()
            pause(2500)
            shot("x29_id_sheet")
            tap("أكبر")
            tap("محسّن")
            shot("x30_id_enhanced")
            compose.onNodeWithTag("strength").performTouchInput { click(Offset(width * 0.05f, height * 0.5f)) }
            assertTrue(ScanSession.pages.all { it.strength > 0.9f })
            shot("x30b_id_strong")
            tag("idSave")
            shot("x30b2_id_save_all")
            back()
            compose.onNodeWithTag("strength").performTouchInput { click(Offset(width * 0.6f, height * 0.5f)) }
            pause()
            tag("faceZoom:الضهر")
            pause(1500)
            shot("x30c_id_preview")
            val bar = compose.onNodeWithTag("previewBar").fetchSemanticsNode().boundsInWindow
            assertTrue("preview bar $bar", bar.height > 40 * ctx.resources.displayMetrics.density && bar.bottom <= inst.uiAutomation.takeScreenshot().height)
            back()
            tag("faceDelete:الوش")
            shot("x30d_id_deleted")
            assertEquals(1, ScanSession.pages.size)
            tag("face:الوش")
            shot("x30e_id_add")
            tap("إلغاء")
            tag("idSave")
            shot("x30f_id_save")
            tap("صورة واحدة")
            pause(5000)
            shot("x30g_id_image_saved")
            back()
            tag("idSave")
            tap("ملف PDF")
            pause(6000)
            shot("x31_id_saved")
            assertEquals(1, Library.list(ctx).count { com.naru.scanner.data.FileMeta.folder(it.name) == com.naru.scanner.data.FileMeta.IDS })
            tap("المزيد")
            sheetTap("إزالة الظلال")
            pause(2500)
            shot("x31b_shadow_tool")
            home()
            tap("الأدوات")
            tool("صور على A4")
            shot("x32_photos_a4")
            back()
            tool("ملفات الموبايل")
            shot("x33_find")
            back()
            Prefs.darkMode = DarkMode.LIGHT
            Prefs.lang = Lang.EN
            pause()
            shot("x34_tools_en_light")
            tap("Files")
            shot("x35_files_en_light")
            doc("Application form.pdf").performClick()
            pause()
            tap("More")
            shot("x36_tools_sheet_en")
          } catch (t: Throwable) {
            TestUtil.screen(ctx, "zz_failure_new")
            throw t
          }
        }
        log("contract was ${contract.name}")
        Prefs.lang = Lang.SYSTEM
        Prefs.darkMode = DarkMode.SYSTEM
        ScanSession.begin(ctx, null)
        com.naru.scanner.data.Vault.lock(ctx)
    }
}
