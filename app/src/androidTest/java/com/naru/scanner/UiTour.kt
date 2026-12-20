package com.naru.scanner

import android.Manifest
import android.graphics.Color
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.naru.scanner.TestUtil.log
import com.naru.scanner.data.Library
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
        compose.onNodeWithText(text).performClick()
        pause(700)
    }

    /** يفتح أداة من شبكة الأدوات (بعد ما ينزل لها لو مش ظاهرة). */
    private fun tool(title: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(title))
        pause(400)
        compose.onNodeWithText(title).performClick()
        pause()
    }

    private fun shot(name: String) {
        pause()
        TestUtil.screen(ctx, name)
        log("shot $name")
    }

    @Test
    fun tour() {
        seed()
        inst.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.CAMERA)
        Prefs.lang = Lang.AR
        Prefs.palette = Palette.NARU
        Prefs.darkMode = DarkMode.DARK
        Prefs.grid = false
        ActivityScenario.launch(MainActivity::class.java).use {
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

            // عارض + كتابة (من تبويب المستندات: الشاشة صغيرة في المحاكي)
            tap("المستندات")
            compose.onAllNodesWithText("عقد إيجار")[0].performClick()
            shot("u08_viewer")
            compose.onNodeWithContentDescription("المزيد").performClick()
            pause(500)
            tap("كتابة وتوقيع")
            tap("نص")
            compose.onNode(hasSetTextAction()).performTextInput("تم التوقيع ✓ Naru")
            tap("إضافة")
            shot("u09_text_added")
            tap("توقيع")
            shot("u10_signature")
            tap("إلغاء")
            back()
            tap("خروج")
            back()

            // الماسح
            seedScan()
            compose.onNodeWithContentDescription("مسح").performClick()
            shot("u11_camera")
            compose.onNodeWithText("2").performClick()
            shot("u12_review")
            tap("مستند")
            shot("u13_review_document")
            tap("قص")
            shot("u14_crop")
            tap("تم")
            tap("محسّن")
            compose.onNodeWithText("حفظ PDF").performClick()
            pause(9000)
            shot("u15_scan_saved")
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
            tap("فاتورة كهرباء")
            tap("ملزمة فيزياء")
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
            tap("Documents")
            shot("u24_docs_light_jade")
        }
        Prefs.lang = Lang.SYSTEM
        Prefs.darkMode = DarkMode.SYSTEM
        Prefs.palette = Palette.NARU
    }
}
