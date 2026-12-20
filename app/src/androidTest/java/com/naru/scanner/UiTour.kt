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
            tap("حفظ")
            tap("نسخة جديدة")
            pause(5000)
            shot("e13_saved_viewer")
            back()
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
            tap("قص")
            shot("u14_crop")
            tap("تم")
            tap("محسّن")
            compose.onNodeWithText("حفظ PDF").performClick()
            pause(9000)
            shot("u15_scan_saved")
            compose.onAllNodesWithText("فاتورة المورد")[0].assertExists()
            back()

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
}
