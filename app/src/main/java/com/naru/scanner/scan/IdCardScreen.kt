package com.naru.scanner.scan

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pdf.IdKind
import com.naru.scanner.pdf.MM
import com.naru.scanner.pdf.PdfTools
import com.naru.scanner.settings.ScanFilter
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.common.TextInputDialog
import com.naru.scanner.ui.common.ZoomState
import com.naru.scanner.ui.common.zoomable
import com.naru.scanner.ui.viewer.ExportSheet
import com.naru.scanner.ui.viewer.SheetAction
import com.naru.scanner.util.MediaSaver
import com.naru.scanner.util.prettyStamp
import com.naru.scanner.util.shareFiles
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

private enum class SaveAs { PDF, SHEET, FACES }

/** البطاقة على ورقة A4: معاينة لكل وش (مسح، تبديل، تكبير)، فلتر بقوته، وحفظ PDF أو صورة. */
@Composable
fun IdCardScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    val pages = ScanSession.pages
    val kind = ScanSession.idKind ?: IdKind.CARD
    var sel by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf<Float?>(null) }
    var saveMenu by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<List<File>?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    // تبديل/إضافة صورة: null = مقفول، -1 = إضافة الوش الناقص، غير كده رقم الصفحة اللي هتتبدل
    var source by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(pages.size) { if (pages.isEmpty() && !finished) nav.popBackStack() }
    val base = if (kind == IdKind.PASSPORT) s.idPassportKind else s.idCardKind
    val name = ScanSession.docName.ifBlank { base + " " + prettyStamp() }
    val at = sel.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val current = pages.getOrNull(at)
    // الأماكن: وش ثم ضهر (null = لسه ناقص)
    val sides: List<ScanPage?> = when {
        kind.faces == 1 -> listOf(pages.firstOrNull())
        ScanSession.frontMissing -> listOf(null, pages.firstOrNull())
        else -> listOf(pages.getOrNull(0), pages.getOrNull(1))
    }
    fun sideName(i: Int) = if (kind.faces == 1) s.idPassportKind else if (i == 0) s.idFront else s.idBack

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val target = source
        source = null
        if (uri != null && target != null) scope.launch(Dispatchers.Main) {
            adding = true
            ScanSession.retakeId = target.takeIf { it >= 0 }
            val ok = runCatching { ScanSession.addUri(ctx, uri) }.getOrNull() != null
            ScanSession.retakeId = null
            adding = false
            if (!ok) ctx.toast(s.cantOpenImage)
        }
    }

    fun camera() {
        ScanSession.retakeId = source?.takeIf { it >= 0 }
        source = null
        nav.popBackStack()
    }

    fun save(how: SaveAs) {
        saveMenu = false
        saving = 0f
        scope.launch(Dispatchers.Main) {
            val r = runCatching {
                when (how) {
                    SaveAs.PDF -> listOf(ScanSession.saveIdPdf(ctx, name) { saving = it })
                    SaveAs.SHEET -> ScanSession.saveIdSheet(ctx, name) { saving = it }
                    SaveAs.FACES -> ScanSession.saveIdFaces(ctx, name, sides.indices.filter { sides[it] != null }.map { sideName(it) }) { saving = it }
                }
            }
            saving = null
            r.onSuccess { files ->
                if (how == SaveAs.PDF) {
                    finished = true
                    nav.navigate(Routes.viewer(files[0])) { popUpTo(Routes.HOME) }
                    ScanSession.finish(ctx)
                } else saved = files
            }.onFailure { ctx.toast(s.problemWith(it.message ?: "")) }
        }
    }

    fun saveDraft() {
        saveMenu = false
        finished = true
        scope.launch(Dispatchers.Main) {
            runCatching { ScanSession.saveDraft(ctx, name) }
                .onSuccess { ctx.toast(s.draftSaved); nav.popBackStack(Routes.HOME, inclusive = false) }
                .onFailure { finished = false; ctx.toast(s.problemWith(it.message ?: "")) }
        }
    }

    BackHandler { nav.popBackStack() }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            NaruTopBar(title = name, subtitle = s.idSheetSub, onBack = { nav.popBackStack() }, onTitleClick = { renaming = true }) {
                Button(
                    onClick = { saveMenu = true }, enabled = pages.isNotEmpty() && saving == null,
                    contentPadding = PaddingValues(horizontal = 16.dp), modifier = Modifier.padding(end = 8.dp).testTag("idSave"),
                ) {
                    Icon(Icons.Outlined.SaveAlt, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s.save, fontWeight = FontWeight.Bold)
                }
            }
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 10.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // معاينة كل وش
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                        sides.forEachIndexed { i, p ->
                            FaceTile(
                                p, sideName(i), selected = p != null && p === current, modifier = Modifier.weight(1f, fill = kind.faces > 1),
                                onClick = {
                                    if (p == null) source = -1L
                                    else if (p === current) preview = true
                                    else sel = pages.indexOf(p)
                                },
                                onZoom = { sel = pages.indexOf(p); preview = true },
                                onDelete = { p?.let { ScanSession.removeFace(it) } },
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(ScanFilter.ORIGINAL, ScanFilter.ENHANCED, ScanFilter.DOCUMENT, ScanFilter.GRAY, ScanFilter.BW).forEach { f ->
                            Pill(f.label(s), current?.filter == f) { pages.forEach { it.filter = f } }
                        }
                    }
                    if (current != null && current.filter != ScanFilter.ORIGINAL) {
                        StrengthRow(current.strength) { v -> pages.forEach { it.strength = v } }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Act(s.crop, Icons.Outlined.Crop) { current?.let { nav.navigate("crop/${it.id}") } }
                        Act(s.rotate, Icons.Outlined.RotateRight) { current?.let { it.rotation = (it.rotation + 90) % 360; it.version++ } }
                        Act(s.replaceShort, Icons.Outlined.Sync) { current?.let { source = it.id } }
                        if (kind.faces > 1) Act(s.idSwap, Icons.Outlined.SwapVert) { ScanSession.swapFaces(); if (pages.size == 2) sel = 1 - at }
                        Act(s.delete, Icons.Outlined.Delete, MaterialTheme.colorScheme.error) { current?.let { ScanSession.removeFace(it) } }
                    }
                }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Sheet(kind, sides, current, onSelect = { p -> if (p === current) preview = true else sel = pages.indexOf(p) }, onAdd = { source = -1L })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(s.idRealSize, ScanSession.idScale == 1f) { ScanSession.idScale = 1f }
                Pill(s.idBigger, ScanSession.idScale != 1f) { ScanSession.idScale = if (kind == IdKind.CARD) 1.5f else 1.4f }
            }
        }
    }

    // جوه نفس الشاشة مش نافذة لوحدها: النوافذ على بعض الموبايلات بتنزل تحت حافة الشاشة وتخبي الأزرار
    if (preview && pages.isNotEmpty()) FacePreview(
        start = at, title = { i -> sideName(if (ScanSession.frontMissing) i + 1 else i) },
        onPage = { sel = it }, onClose = { preview = false },
        onCrop = { p -> preview = false; nav.navigate("crop/${p.id}") },
        onReplace = { p -> preview = false; source = p.id },
        onDelete = { p -> ScanSession.removeFace(p); if (pages.isEmpty()) preview = false },
    )
    }

    // ───── الاختيارات ─────
    if (saveMenu) ExportSheet(
        s.save,
        listOfNotNull(
            SheetAction(s.saveAsPdf, Icons.Outlined.PictureAsPdf, Color(0xFFEF4444)) { save(SaveAs.PDF) } to s.saveAsPdfSub,
            SheetAction(s.saveAsSheet, Icons.Outlined.Image, Color(0xFF2F7BFF)) { save(SaveAs.SHEET) } to s.saveAsSheetSub,
            if (pages.size > 1) SheetAction(s.saveAsFaces, Icons.Outlined.Collections, Color(0xFF12B886)) { save(SaveAs.FACES) } to s.saveAsFacesSub else null,
            SheetAction(s.saveDraft, Icons.Outlined.EditNote, Color(0xFFF2A900)) { saveDraft() } to s.saveDraftSub,
        ),
        onDismiss = { saveMenu = false },
        header = { FolderChoice() },
    )
    source?.let {
        AlertDialog(
            onDismissRequest = { source = null },
            title = { Text(if (it >= 0) s.replace else if (sides.firstOrNull() == null) s.idAddFront else s.idAddBack) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Choice(s.fromCamera, Icons.Outlined.CameraAlt) { camera() }
                    Choice(s.fromGallery, Icons.Outlined.PhotoLibrary) { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                }
            },
            confirmButton = { TextButton(onClick = { source = null }) { Text(s.cancel) } },
        )
    }
    saved?.let { files ->
        AlertDialog(
            onDismissRequest = { saved = null },
            title = { Text(s.savedToGallery) },
            text = { Text(MediaSaver.displayPath(name)) },
            confirmButton = {
                TextButton(onClick = {
                    saved = null
                    finished = true
                    nav.popBackStack(Routes.HOME, inclusive = false)
                    ScanSession.clear(ctx)
                }) { Text(s.done, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { ctx.shareFiles(files, "image/jpeg") }) { Text(s.share) } },
        )
    }
    if (adding) ProgressDialog(s.working, null)
    saving?.let { ProgressDialog(s.processing, it, "${(it * 100).toInt()}%") }
    if (renaming) TextInputDialog(
        title = s.fileName, initial = name, label = s.fileName,
        onConfirm = { v -> renaming = false; if (v.isNotBlank()) ScanSession.docName = v.trim() },
        onDismiss = { renaming = false },
    )
}

/** ورقة الـ A4 زي ما هتطلع. */
@Composable
private fun Sheet(kind: IdKind, sides: List<ScanPage?>, current: ScanPage?, onSelect: (ScanPage) -> Unit, onAdd: () -> Unit) {
    val ctx = LocalContext.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            Modifier.aspectRatio(595.28f / 841.89f).shadow(8.dp, RoundedCornerShape(4.dp)).background(Color.White).testTag("idSheet"),
        ) {
            val k = maxWidth.value / 595.28f
            val previews = sides.map { p ->
                val b by produceState<Bitmap?>(null, p?.key()) { value = p?.let { ScanSession.preview(ctx, it, 1100) } }
                b
            }
            val land = previews.map { it == null || it.width >= it.height }
            PdfTools.cardSlots(kind, ScanSession.idScale, land).forEachIndexed { i, r ->
                val shape = RoundedCornerShape((kind.radiusMm * MM * ScanSession.idScale * k).dp)
                val m = Modifier.offset((r[0] * k).dp, (r[1] * k).dp).size((r[2] * k).dp, (r[3] * k).dp)
                val p = sides[i]
                if (p != null) {
                    val on = p === current && sides.count { it != null } > 1
                    Box(
                        m.clip(shape).background(Color(0xFFF1F1F1))
                            .border(if (on) 2.dp else 0.5.dp, if (on) MaterialTheme.colorScheme.primary else Color(0xFFCCCCCC), shape)
                            .clickable { onSelect(p) }.testTag("idFace$i"),
                        contentAlignment = Alignment.Center,
                    ) {
                        val b = previews[i]
                        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.High)
                        else CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                } else {
                    Box(
                        m.clip(shape).background(Color(0xFFF6F6F6)).border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), shape).clickable(onClick = onAdd),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.AddAPhoto, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
                }
            }
        }
    }
}

/** صورة وش واحد: تكبير، ومسح بالـ ✕. لو ناقص: زرار إضافة. */
@Composable
private fun FaceTile(p: ScanPage?, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit, onZoom: () -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val thumb by produceState<Bitmap?>(null, p?.key()) { value = p?.let { ScanSession.preview(ctx, it, 420) } }
    Box(
        modifier.height(92.dp).clip(shape).background(cs.surfaceContainerHighest)
            .border(if (selected) 2.5.dp else 1.dp, if (selected) cs.primary else cs.outlineVariant, shape).clickable(onClick = onClick).testTag("face:$label"),
        contentAlignment = Alignment.Center,
    ) {
        if (p == null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 24.dp)) {
                Icon(Icons.Outlined.AddAPhoto, null, tint = cs.primary)
                Text(if (label == s.idFront) s.idAddFront else s.idAddBack, style = MaterialTheme.typography.labelMedium, color = cs.primary, modifier = Modifier.padding(top = 4.dp))
            }
            return@Box
        }
        val b = thumb
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize().padding(4.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
        else CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Dot(Icons.Outlined.Close, s.delete, Modifier.align(Alignment.TopEnd).testTag("faceDelete:$label"), onDelete)
        Dot(Icons.Outlined.ZoomOutMap, s.preview, Modifier.align(Alignment.BottomEnd).testTag("faceZoom:$label"), onZoom)
        Text(
            label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White,
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.62f)).padding(horizontal = 9.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun Dot(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.padding(4.dp).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.62f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(17.dp), tint = Color.White) }
}

/** معاينة كبيرة لكل وش بزووم، ومنها: قص، لف، تبديل، مسح. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FacePreview(
    start: Int, title: (Int) -> String, onPage: (Int) -> Unit, onClose: () -> Unit,
    onCrop: (ScanPage) -> Unit, onReplace: (ScanPage) -> Unit, onDelete: (ScanPage) -> Unit,
) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val pages = ScanSession.pages
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(Color(0xFF0C0C0E)).pointerInput(Unit) { detectTapGestures { } }) {
        val pager = rememberPagerState(start) { pages.size }
        LaunchedEffect(pager.currentPage) { onPage(pager.currentPage) }
        val p = pages.getOrNull(pager.currentPage)
        Column(Modifier.fillMaxSize().testTag("facePreview")) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, s.back, tint = Color.White) }
                Text(title(pager.currentPage), color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth(), key = { i -> pages.getOrNull(i)?.id ?: i }) { i ->
                val f = pages.getOrNull(i) ?: return@HorizontalPager
                val zoom = remember(f.id) { ZoomState() }
                val b by produceState<Bitmap?>(null, f.key()) { value = ScanSession.preview(ctx, f, 1900) }
                Box(Modifier.fillMaxSize().clipToBounds().padding(14.dp), contentAlignment = Alignment.Center) {
                    val x = b
                    if (x != null) Image(x.asImageBitmap(), null, Modifier.fillMaxSize().zoomable(zoom), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
                    else CircularProgressIndicator()
                }
            }
            if (p != null) {
                if (p.filter != ScanFilter.ORIGINAL) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    StrengthRow(p.strength, Modifier.padding(top = 6.dp)) { v -> pages.forEach { it.strength = v } }
                }
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 6.dp).testTag("previewBar"), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Act(s.crop, Icons.Outlined.Crop) { onCrop(p) }
                        Act(s.rotate, Icons.Outlined.RotateRight) { p.rotation = (p.rotation + 90) % 360; p.version++ }
                        Act(s.replaceShort, Icons.Outlined.Sync) { onReplace(p) }
                        Act(s.delete, Icons.Outlined.Delete, MaterialTheme.colorScheme.error) { onDelete(p) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(label: String, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(
        label, style = MaterialTheme.typography.labelLarge, color = if (on) cs.onPrimary else cs.onSurface, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) cs.primary else cs.surfaceContainerHighest)
            .clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 8.dp),
    )
}

@Composable
private fun Choice(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(label, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Act(label: String, icon: ImageVector, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp).width(58.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = tint)
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1, textAlign = TextAlign.Center)
    }
}
