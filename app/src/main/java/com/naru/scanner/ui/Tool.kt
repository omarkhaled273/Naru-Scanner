package com.naru.scanner.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.automirrored.outlined.BrandingWatermark
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.ui.graphics.vector.ImageVector

enum class Tool(val id: String, val title: String, val subtitle: String, val icon: ImageVector) {
    SCAN("scan", "مسح مستند", "صوّر أي ورقة وحوّلها PDF", Icons.Outlined.CameraAlt),
    IMAGES_TO_PDF("images", "صور ← PDF", "حوّل صور المعرض لملف واحد", Icons.Outlined.AddPhotoAlternate),
    EXTRACT_IMAGES("extract", "استخراج الصور", "الصور الأصلية بنفس جودتها", Icons.Outlined.Collections),
    PDF_TO_IMAGES("render", "PDF ← صور", "كل صفحة صورة بدقة عالية", Icons.Outlined.Image),
    EDIT("edit", "كتابة وتوقيع", "ضيف نص أو توقيع أو صورة", Icons.Outlined.Gesture),
    ORGANIZE("organize", "ترتيب الصفحات", "رتّب ولف واحذف الصفحات", Icons.Outlined.ViewModule),
    MERGE("merge", "دمج ملفات", "اجمع كذا PDF في ملف واحد", Icons.AutoMirrored.Outlined.MergeType),
    SPLIT("split", "تقسيم واستخراج", "طلّع صفحات معيّنة أو قسّم الملف", Icons.Outlined.ContentCut),
    WATERMARK("watermark", "علامة مائية", "اسمك أو شعارك على كل الصفحات", Icons.AutoMirrored.Outlined.BrandingWatermark),
    PAGE_NUMBERS("numbers", "ترقيم الصفحات", "أرقام عربي أو إنجليزي", Icons.Outlined.FormatListNumbered),
    COMPRESS("compress", "ضغط PDF", "صغّر حجم الملف", Icons.Outlined.UnfoldLess),
    PROTECT("protect", "حماية بكلمة سر", "قفل الملف بتشفير AES-256", Icons.Outlined.Lock),
    UNLOCK("unlock", "إزالة كلمة السر", "افتح الملف المحمي واحفظه عادي", Icons.Outlined.LockOpen);

    companion object {
        fun byId(id: String?): Tool? = entries.firstOrNull { it.id == id }
    }
}
