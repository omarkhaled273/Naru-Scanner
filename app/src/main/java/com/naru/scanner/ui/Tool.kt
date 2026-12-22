package com.naru.scanner.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.BrandingWatermark
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.naru.scanner.i18n.Str

enum class ToolCat { CREATE, EDIT, ORGANIZE, CONVERT, SECURE }

/** pro = متاحة في Naru Scanner Pro بس. */
enum class Tool(val id: String, val icon: ImageVector, val cat: ToolCat, val tint: Color, val pro: Boolean = false) {
    SCAN("scan", Icons.Outlined.CameraAlt, ToolCat.CREATE, Color(0xFFFF7A1A)),
    ID_CARD("idcard", Icons.Outlined.Badge, ToolCat.CREATE, Color(0xFF12B886)),
    IMAGES_TO_PDF("images", Icons.Outlined.AddPhotoAlternate, ToolCat.CREATE, Color(0xFF2F7BFF)),
    PHOTOS_A4("photosa4", Icons.Outlined.GridView, ToolCat.CREATE, Color(0xFF8B5CF6)),
    FIND_PDFS("folders", Icons.Outlined.FolderOpen, ToolCat.CREATE, Color(0xFFF2A900)),
    EDIT("edit", Icons.Outlined.Edit, ToolCat.EDIT, Color(0xFFFF5C8A)),
    SIGN("sign", Icons.Outlined.Gesture, ToolCat.EDIT, Color(0xFF6E7BFF)),
    FILL_FORM("form", Icons.Outlined.Checklist, ToolCat.EDIT, Color(0xFF12B886)),
    REDACT("redact", Icons.Outlined.VisibilityOff, ToolCat.EDIT, Color(0xFFEF4444), pro = true),
    SHADOWS("shadows", Icons.Outlined.WbSunny, ToolCat.EDIT, Color(0xFFF2A900)),
    WATERMARK("watermark", Icons.AutoMirrored.Outlined.BrandingWatermark, ToolCat.EDIT, Color(0xFF22C3EE)),
    PAGE_NUMBERS("numbers", Icons.Outlined.FormatListNumbered, ToolCat.EDIT, Color(0xFFFF7A1A)),
    ORGANIZE("organize", Icons.Outlined.ViewModule, ToolCat.ORGANIZE, Color(0xFF6E7BFF)),
    MERGE("merge", Icons.AutoMirrored.Outlined.MergeType, ToolCat.ORGANIZE, Color(0xFF12B886)),
    SPLIT("split", Icons.Outlined.ContentCut, ToolCat.ORGANIZE, Color(0xFFFF7A1A)),
    COMPRESS("compress", Icons.Outlined.UnfoldLess, ToolCat.ORGANIZE, Color(0xFF2F7BFF)),
    EXTRACT_TEXT("text", Icons.Outlined.TextSnippet, ToolCat.CONVERT, Color(0xFF22C3EE)),
    SEARCHABLE("searchable", Icons.Outlined.ManageSearch, ToolCat.CONVERT, Color(0xFF8B5CF6), pro = true),
    SUGGEST_NAME("suggest", Icons.Outlined.AutoAwesome, ToolCat.CONVERT, Color(0xFFFF5C8A)),
    PDF_TO_IMAGES("render", Icons.Outlined.Image, ToolCat.CONVERT, Color(0xFF6E7BFF)),
    EXTRACT_IMAGES("extract", Icons.Outlined.Collections, ToolCat.CONVERT, Color(0xFF12B886), pro = true),
    PROTECT("protect", Icons.Outlined.Lock, ToolCat.SECURE, Color(0xFFEF4444), pro = true),
    UNLOCK("unlock", Icons.Outlined.LockOpen, ToolCat.SECURE, Color(0xFF8B5CF6), pro = true),
    VAULT("vault", Icons.Outlined.Shield, ToolCat.SECURE, Color(0xFF2F7BFF), pro = true),
    TRASH("trash", Icons.Outlined.DeleteSweep, ToolCat.SECURE, Color(0xFF8A8F98));

    fun title(s: Str): String = when (this) {
        SCAN -> s.tScan
        ID_CARD -> s.tIdCard
        IMAGES_TO_PDF -> s.tImages
        PHOTOS_A4 -> s.tPhotosA4
        FIND_PDFS -> s.tFind
        EDIT -> s.tEdit
        SIGN -> s.tSign
        FILL_FORM -> s.tForm
        REDACT -> s.tRedact
        SHADOWS -> s.tShadows
        WATERMARK -> s.tWatermark
        PAGE_NUMBERS -> s.tNumbers
        ORGANIZE -> s.tOrganize
        MERGE -> s.tMerge
        SPLIT -> s.tSplit
        COMPRESS -> s.tCompress
        EXTRACT_TEXT -> s.tText
        SEARCHABLE -> s.tSearchable
        SUGGEST_NAME -> s.tSuggest
        PDF_TO_IMAGES -> s.tRender
        EXTRACT_IMAGES -> s.tExtract
        PROTECT -> s.tProtect
        UNLOCK -> s.tUnlock
        VAULT -> s.tVault
        TRASH -> s.tTrash
    }

    fun subtitle(s: Str): String = when (this) {
        SCAN -> s.tScanSub
        ID_CARD -> s.tIdCardSub
        IMAGES_TO_PDF -> s.tImagesSub
        PHOTOS_A4 -> s.tPhotosA4Sub
        FIND_PDFS -> s.tFindSub
        EDIT -> s.tEditSub
        SIGN -> s.tSignSub
        FILL_FORM -> s.tFormSub
        REDACT -> s.tRedactSub
        SHADOWS -> s.tShadowsSub
        WATERMARK -> s.tWatermarkSub
        PAGE_NUMBERS -> s.tNumbersSub
        ORGANIZE -> s.tOrganizeSub
        MERGE -> s.tMergeSub
        SPLIT -> s.tSplitSub
        COMPRESS -> s.tCompressSub
        EXTRACT_TEXT -> s.tTextSub
        SEARCHABLE -> s.tSearchableSub
        SUGGEST_NAME -> s.tSuggestSub
        PDF_TO_IMAGES -> s.tRenderSub
        EXTRACT_IMAGES -> s.tExtractSub
        PROTECT -> s.tProtectSub
        UNLOCK -> s.tUnlockSub
        VAULT -> s.tVaultSub
        TRASH -> s.tTrashSub
    }

    companion object {
        fun byId(id: String?): Tool? = entries.firstOrNull { it.id == id }
    }
}

fun ToolCat.title(s: Str): String = when (this) {
    ToolCat.CREATE -> s.catCreate
    ToolCat.EDIT -> s.catEdit
    ToolCat.ORGANIZE -> s.catOrganize
    ToolCat.CONVERT -> s.catConvert
    ToolCat.SECURE -> s.catSecure
}
