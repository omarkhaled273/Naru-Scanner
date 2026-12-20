package com.naru.scanner.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.BrandingWatermark
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.naru.scanner.i18n.Str

enum class ToolCat { CREATE, EDIT, ORGANIZE, SECURE }

/** pro = متاحة في Naru Scanner Pro بس. */
enum class Tool(val id: String, val icon: ImageVector, val cat: ToolCat, val tint: Color, val pro: Boolean = false) {
    SCAN("scan", Icons.Outlined.CameraAlt, ToolCat.CREATE, Color(0xFFFF7A1A)),
    IMAGES_TO_PDF("images", Icons.Outlined.AddPhotoAlternate, ToolCat.CREATE, Color(0xFF2F7BFF)),
    EXTRACT_IMAGES("extract", Icons.Outlined.Collections, ToolCat.CREATE, Color(0xFF12B886), pro = true),
    PDF_TO_IMAGES("render", Icons.Outlined.Image, ToolCat.CREATE, Color(0xFF8B5CF6)),
    EDIT("edit", Icons.Outlined.Edit, ToolCat.EDIT, Color(0xFFFF5C8A)),
    WATERMARK("watermark", Icons.AutoMirrored.Outlined.BrandingWatermark, ToolCat.EDIT, Color(0xFF22C3EE)),
    PAGE_NUMBERS("numbers", Icons.Outlined.FormatListNumbered, ToolCat.EDIT, Color(0xFFF2A900)),
    ORGANIZE("organize", Icons.Outlined.ViewModule, ToolCat.ORGANIZE, Color(0xFF6E7BFF)),
    MERGE("merge", Icons.AutoMirrored.Outlined.MergeType, ToolCat.ORGANIZE, Color(0xFF12B886)),
    SPLIT("split", Icons.Outlined.ContentCut, ToolCat.ORGANIZE, Color(0xFFFF7A1A)),
    COMPRESS("compress", Icons.Outlined.UnfoldLess, ToolCat.SECURE, Color(0xFF2F7BFF)),
    PROTECT("protect", Icons.Outlined.Lock, ToolCat.SECURE, Color(0xFFEF4444), pro = true),
    UNLOCK("unlock", Icons.Outlined.LockOpen, ToolCat.SECURE, Color(0xFF8B5CF6), pro = true);

    fun title(s: Str): String = when (this) {
        SCAN -> s.tScan
        IMAGES_TO_PDF -> s.tImages
        EXTRACT_IMAGES -> s.tExtract
        PDF_TO_IMAGES -> s.tRender
        EDIT -> s.tEdit
        WATERMARK -> s.tWatermark
        PAGE_NUMBERS -> s.tNumbers
        ORGANIZE -> s.tOrganize
        MERGE -> s.tMerge
        SPLIT -> s.tSplit
        COMPRESS -> s.tCompress
        PROTECT -> s.tProtect
        UNLOCK -> s.tUnlock
    }

    fun subtitle(s: Str): String = when (this) {
        SCAN -> s.tScanSub
        IMAGES_TO_PDF -> s.tImagesSub
        EXTRACT_IMAGES -> s.tExtractSub
        PDF_TO_IMAGES -> s.tRenderSub
        EDIT -> s.tEditSub
        WATERMARK -> s.tWatermarkSub
        PAGE_NUMBERS -> s.tNumbersSub
        ORGANIZE -> s.tOrganizeSub
        MERGE -> s.tMergeSub
        SPLIT -> s.tSplitSub
        COMPRESS -> s.tCompressSub
        PROTECT -> s.tProtectSub
        UNLOCK -> s.tUnlockSub
    }

    companion object {
        fun byId(id: String?): Tool? = entries.firstOrNull { it.id == id }
    }
}

fun ToolCat.title(s: Str): String = when (this) {
    ToolCat.CREATE -> s.catCreate
    ToolCat.EDIT -> s.catEdit
    ToolCat.ORGANIZE -> s.catOrganize
    ToolCat.SECURE -> s.catSecure
}
