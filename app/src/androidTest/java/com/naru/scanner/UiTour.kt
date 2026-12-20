package com.naru.scanner

import android.graphics.Color
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.naru.scanner.TestUtil.log
import com.naru.scanner.data.Library
import com.naru.scanner.pdf.PageFit
import com.naru.scanner.pdf.PdfOps
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** جولة على الشاشات: بتاخد صورة لكل شاشة عشان نراجع الشكل. */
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

    private fun pause(ms: Long = 1200) {
        compose.waitForIdle()
        Thread.sleep(ms)
        compose.waitForIdle()
    }

    private fun back() {
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        pause(800)
    }

    /** يفتح أداة من شبكة الأدوات (بعد ما ينزل لها لو مش ظاهرة). */
    private fun tool(title: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(title))
        pause(400)
        compose.onNodeWithText(title).performClick()
    }

    private fun shot(name: String) {
        pause()
        TestUtil.screen(ctx, name)
        log("shot $name")
    }

    @Test
    fun tour() {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            shot("u01_home")
            compose.onNodeWithText("الأدوات").performClick()
            shot("u02_tools")
            compose.onNodeWithText("مستنداتي").performClick()
            pause()

            compose.onNodeWithText("عقد إيجار").performClick()
            shot("u03_viewer")
            compose.onNodeWithContentDescription("المزيد").performClick()
            shot("u04_viewer_menu")
            compose.onNodeWithText("ترتيب الصفحات").performClick()
            shot("u05_organize")
            // نحدد أول صفحة (بالضغط فوق رقمها) عشان شريط الأدوات يظهر
            val label = compose.onAllNodesWithText("1")[0].fetchSemanticsNode().boundsInRoot
            compose.onRoot().performTouchInput { click(Offset(label.center.x, label.top - 90f)) }
            shot("u05b_organize_selected")
            back()

            compose.onNodeWithContentDescription("المزيد").performClick()
            pause(500)
            compose.onNodeWithText("كتابة وتوقيع").performClick()
            shot("u06_edit")
            compose.onNodeWithText("نص").performClick()
            pause(600)
            compose.onNode(hasSetTextAction()).performTextInput("تم التوقيع ✓ Naru")
            shot("u07_text_dialog")
            compose.onNodeWithText("إضافة").performClick()
            shot("u08_text_added")
            compose.onNodeWithText("توقيع").performClick()
            shot("u09_signature")
            compose.onNodeWithText("إلغاء").performClick()
            pause(500)
            compose.onNodeWithText("حفظ").performClick()
            pause(500)
            compose.onNodeWithText("نسخة جديدة").performClick()
            shot("u10_saved_viewer")
            back()
            back()

            compose.onNodeWithText("الأدوات").performClick()
            pause()
            tool("استخراج الصور")
            shot("u11_extract_pick")
            compose.onNodeWithText("ملزمة فيزياء").performClick()
            shot("u12_extract_options")
            compose.onNodeWithText("استخرج الصور").performClick()
            pause(4000)
            shot("u13_extract_done")
            back()

            tool("دمج ملفات")
            pause()
            compose.onNodeWithText("فاتورة كهرباء").performClick()
            compose.onNodeWithText("ملزمة فيزياء").performClick()
            shot("u14_merge_pick")
            compose.onNodeWithText("التالي (2)").performClick()
            shot("u15_merge_options")
            compose.onNodeWithText("ادمج الملفات").performClick()
            pause(3000)
            shot("u15b_merge_done")
            back()

            tool("علامة مائية")
            pause()
            compose.onNodeWithText("فاتورة كهرباء").performClick()
            shot("u16_watermark")
            back()

            compose.onNodeWithText("مستنداتي").performClick()
            pause()
            compose.onNodeWithText("كشف حساب").performClick()
            shot("u17_locked")
            back()
        }
    }
}
