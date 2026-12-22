@file:OptIn(ExperimentalFoundationApi::class)

package com.naru.scanner.scan

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.IconButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import com.naru.scanner.ui.common.TextInputDialog
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.i18n.Str
import com.naru.scanner.settings.Prefs
import com.naru.scanner.settings.ScanFilter
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.common.ZoomState
import com.naru.scanner.ui.common.zoomable
import com.naru.scanner.ui.viewer.ExportSheet
import com.naru.scanner.ui.viewer.SheetAction
import com.naru.scanner.util.MediaSaver
import com.naru.scanner.util.prettyStamp
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

fun ScanFilter.label(s: Str) = when (this) {
    ScanFilter.ORIGINAL -> s.fOriginal
    ScanFilter.ENHANCED -> s.fEnhanced
    ScanFilter.DOCUMENT -> s.fDocument
    ScanFilter.GRAY -> s.fGray
    ScanFilter.BW -> s.fBW
}

@Composable
fun ReviewScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    val pages = ScanSession.pages
    val pager = rememberPagerState { pages.size }
    var applyAll by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf<Float?>(null) }
    var saveMenu by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    // لو فيه أكتر من صفحة بنبدأ بعرض كل الصفحات (ترتيب + اسم الملف) زي CamScanner
    var grid by rememberSaveable { mutableStateOf(pages.size > 1) }

    LaunchedEffect(Unit) {
        if (ScanSession.docName.isBlank()) ScanSession.docName = s.scanName + " " + prettyStamp()
    }
    LaunchedEffect(pages.size) {
        if (pages.isEmpty() && !finished) nav.popBackStack()
        else if (pager.currentPage >= pages.size) pager.scrollToPage(pages.size - 1)
    }
    val current = pages.getOrNull(pager.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))
    val name = ScanSession.docName.ifBlank { s.scanName + " " + prettyStamp() }

    fun finishTo(route: String) {
        finished = true
        nav.navigate(route) { popUpTo(Routes.HOME) }
        ScanSession.finish(ctx)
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

    fun savePdf() {
        saveMenu = false
        saving = 0f
        scope.launch(Dispatchers.Main) {
            val r = runCatching { ScanSession.savePdf(ctx, name) { saving = it } }
            saving = null
            r.onSuccess { finishTo(Routes.viewer(it)) }.onFailure { ctx.toast(s.problemWith(it.message ?: "")) }
        }
    }

    fun saveImages() {
        saveMenu = false
        saving = 0f
        scope.launch(Dispatchers.Main) {
            val r = runCatching { ScanSession.saveImages(ctx, name) { saving = it } }
            saving = null
            r.onSuccess {
                ctx.toast(s.imagesSaved(it, MediaSaver.displayPath(name)))
                finished = true
                nav.popBackStack(Routes.HOME, inclusive = false)
                ScanSession.clear(ctx)
            }.onFailure { ctx.toast(s.problemWith(it.message ?: "")) }
        }
    }

    BackHandler { if (!grid && pages.size > 1) grid = true else nav.popBackStack() }

    Scaffold(
        topBar = {
            NaruTopBar(
                title = name,
                subtitle = s.scanPages(pages.size),
                onBack = { if (!grid && pages.size > 1) grid = true else nav.popBackStack() },
                onTitleClick = { renaming = true },
            ) {
                if (!grid && pages.size > 1) {
                    IconButton(onClick = { grid = true }) { Icon(Icons.Outlined.ViewModule, s.allPages) }
                }
                Button(
                    onClick = { saveMenu = true },
                    enabled = pages.isNotEmpty() && saving == null,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier = Modifier.padding(end = 8.dp).testTag("scanSave"),
                ) {
                    Icon(Icons.Outlined.SaveAlt, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s.save, fontWeight = FontWeight.Bold)
                }
            }
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                if (grid) {
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ReviewAction(s.addPage, Icons.Outlined.AddAPhoto) { ScanSession.retakeId = null; nav.popBackStack() }
                        Spacer(Modifier.weight(1f))
                        Text(
                            s.arrangeHint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(2f), maxLines = 3,
                        )
                    }
                } else {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 8.dp, bottom = 4.dp)) {
                        if (current != null) FilterStrip(current, applyAll)
                        if (current != null && current.filter != ScanFilter.ORIGINAL) {
                            StrengthRow(current.strength, onDone = { Prefs.filterStrength = current.strength }) { v ->
                                if (applyAll) pages.forEach { it.strength = v } else current.strength = v
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(s.applyAll, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            Switch(checked = applyAll, onCheckedChange = { applyAll = it }, modifier = Modifier.scale(0.8f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            ReviewAction(s.crop, Icons.Outlined.Crop) { current?.let { nav.navigate("crop/${it.id}") } }
                            ReviewAction(s.rotate, Icons.Outlined.RotateRight) {
                                current?.let { it.rotation = (it.rotation + 90) % 360; it.version++ }
                            }
                            ReviewAction(s.retake, Icons.Outlined.Replay) {
                                current?.let { ScanSession.retakeId = it.id; nav.popBackStack() }
                            }
                            ReviewAction(s.addPage, Icons.Outlined.AddAPhoto) { ScanSession.retakeId = null; nav.popBackStack() }
                            ReviewAction(s.delete, Icons.Outlined.Delete, MaterialTheme.colorScheme.error) {
                                current?.let { p -> pages.remove(p) }
                            }
                        }
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
            if (grid) {
                PagesGrid(
                    pages = pages,
                    onOpen = { i -> grid = false; scope.launch { pager.scrollToPage(i) } },
                    onAdd = { ScanSession.retakeId = null; nav.popBackStack() },
                    onDelete = { p -> pages.remove(p) },
                )
            } else {
                HorizontalPager(
                    state = pager,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    pageSpacing = 10.dp,
                    modifier = Modifier.fillMaxSize(),
                    key = { i -> pages.getOrNull(i)?.id ?: i },
                ) { i ->
                    val p = pages.getOrNull(i)
                    if (p != null) PagePreview(p, i + 1, pages.size)
                }
            }
        }
    }

    saving?.let { ProgressDialog(s.processing, it, "${(it * 100).toInt()}%") }
    if (renaming) {
        TextInputDialog(
            title = s.fileName, initial = name, label = s.fileName,
            onConfirm = { v -> renaming = false; if (v.isNotBlank()) ScanSession.docName = v.trim() },
            onDismiss = { renaming = false },
        )
    }
    if (saveMenu) ExportSheet(
        s.save,
        listOf(
            SheetAction(s.saveAsPdf, Icons.Outlined.PictureAsPdf, Color(0xFFEF4444)) { savePdf() } to s.saveAsPdfScanSub,
            SheetAction(s.saveAsImages, Icons.Outlined.Collections, Color(0xFF12B886)) { saveImages() } to s.saveAsImagesSub,
            SheetAction(s.saveDraft, Icons.Outlined.EditNote, Color(0xFFF2A900)) { saveDraft() } to s.saveDraftSub,
        ),
        onDismiss = { saveMenu = false },
        header = { FolderChoice() },
    )
}

/** كل الصفحات في شبكة: اضغط عشان تفتح، واضغط مطوّل واسحب عشان ترتّب. */
@Composable
private fun PagesGrid(
    pages: androidx.compose.runtime.snapshots.SnapshotStateList<ScanPage>,
    onOpen: (Int) -> Unit,
    onAdd: () -> Unit,
    onDelete: (ScanPage) -> Unit,
) {
    val s = LocalStr.current
    val state = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var dragId by remember { mutableStateOf<Long?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) } // إحداثيات الشاشة
    var grab by remember { mutableStateOf(Offset.Zero) }
    // مكان كل صفحة على الشاشة (بيشتغل صح مع العربي من اليمين للشمال)
    val bounds = remember { HashMap<Long, androidx.compose.ui.geometry.Rect>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val edge = with(LocalDensity.current) { 64.dp.toPx() }

    fun itemAt(root: Offset): Long? = bounds.entries.firstOrNull { it.value.contains(root) }?.key

    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        state = state,
        contentPadding = PaddingValues(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("pagesGrid")
            .onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val startRoot = origin + down.position
                    val id = itemAt(startRoot) ?: return@awaitEachGesture
                    // ضغطة مطوّلة: الصباع ثابت 450ms (بالوقت أو بتوقيت الأحداث)
                    val t0 = System.currentTimeMillis()
                    var ok = false
                    while (!ok) {
                        val left = (450L - (System.currentTimeMillis() - t0)).coerceIn(1L, 450L)
                        val ev = withTimeoutOrNull(left) { awaitPointerEvent(PointerEventPass.Initial) }
                        if (ev == null) { ok = true; break }
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        if (!ch.pressed) return@awaitEachGesture
                        if (ch.uptimeMillis - down.uptimeMillis >= 450L) ok = true
                        else if ((ch.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                    }
                    val r0 = bounds[id] ?: return@awaitEachGesture
                    dragId = id
                    finger = startRoot
                    grab = startRoot - r0.topLeft
                    var last = down.position
                    // بعد أي تبديل بنستنى الشاشة تتحدث قبل ما نبدّل مع نفس الصفحة تاني (عشان ماترجعش مكانها)
                    var lastSwap: Long? = null
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) { ch.consume(); break }
                        finger += ch.position - last
                        last = ch.position
                        ev.changes.forEach { it.consume() }
                        val target = itemAt(finger)
                        if (target == null || target == id) {
                            lastSwap = null
                        } else if (target != lastSwap) {
                            val from = pages.indexOfFirst { it.id == id }
                            val to = pages.indexOfFirst { it.id == target }
                            if (from >= 0 && to >= 0) { pages.add(to, pages.removeAt(from)); lastSwap = target }
                        }
                        val y = finger.y - origin.y
                        val h = state.layoutInfo.viewportSize.height
                        if (y < edge) scope.launch { state.scrollBy(-18f) }
                        else if (y > h - edge) scope.launch { state.scrollBy(18f) }
                    }
                    dragId = null
                }
            },
    ) {
        itemsIndexed(pages, key = { _, p -> p.id }) { i, p ->
            val dragging = p.id == dragId
            DisposableEffect(p.id) { onDispose { bounds.remove(p.id) } }
            Box(
                Modifier
                    .zIndex(if (dragging) 1f else 0f)
                    .then(if (dragging) Modifier else Modifier.animateItemPlacement())
                    .onGloballyPositioned { bounds[p.id] = it.boundsInRoot() }
                    .graphicsLayer {
                        if (dragging) {
                            val r = bounds[p.id]
                            if (r != null) {
                                translationX = finger.x - grab.x - r.left
                                translationY = finger.y - grab.y - r.top
                            }
                            scaleX = 1.07f
                            scaleY = 1.07f
                            alpha = 0.92f
                        }
                    },
            ) {
                PageCell(p, i + 1, dragging, onClick = { onOpen(i) }, onDelete = { onDelete(p) })
            }
        }
        item(key = "add") {
            Column(
                Modifier
                    .aspectRatio(0.72f)
                    .clip(RoundedCornerShape(14.dp))
                    .border(2.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                    .clickable(onClick = onAdd),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Outlined.AddAPhoto, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
                Text(s.addPage, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun PageCell(p: ScanPage, n: Int, dragging: Boolean, onClick: () -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val thumb by produceState<Bitmap?>(null, p.key()) { value = ScanSession.preview(ctx, p, 360) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .shadow(if (dragging) 16.dp else 4.dp, RoundedCornerShape(12.dp))
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(if (dragging) 2.5.dp else 0.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            val t = thumb
            if (t != null) Image(t.asImageBitmap(), null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
            else CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)).clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Close, s.delete, Modifier.size(16.dp), tint = Color.White) }
        }
        Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(50), modifier = Modifier.padding(top = 6.dp)) {
            Text("$n", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 1.dp))
        }
    }
}

@Composable
private fun PagePreview(p: ScanPage, n: Int, total: Int) {
    val ctx = LocalContext.current
    val zoom = remember(p.id) { ZoomState() }
    val bmp by produceState<Bitmap?>(null, p.key()) {
        value = ScanSession.preview(ctx, p, 1600)
    }
    // لما تكبّر بنجيب نسخة أدق
    val hiWanted = zoom.scale > 1.6f
    val hi by produceState<Bitmap?>(null, p.key(), hiWanted) {
        value = if (hiWanted) ScanSession.preview(ctx, p, 3000) else null
    }
    LaunchedEffect(p.key()) { zoom.reset() }
    Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        Crossfade(targetState = bmp, label = "page") { b ->
            if (b == null) {
                CircularProgressIndicator()
            } else {
                Box(Modifier.fillMaxSize().testTag("reviewPage").zoomable(zoom), contentAlignment = Alignment.Center) {
                    Image(
                        (hi ?: b).asImageBitmap(), null,
                        Modifier
                            .aspectRatio(b.width.toFloat() / b.height)
                            .shadow(14.dp, RoundedCornerShape(6.dp))
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White),
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                    )
                }
            }
        }
        Surface(
            color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(50),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
        ) {
            Text("$n / $total", color = Color.White, style = MaterialTheme.typography.labelMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr), modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))
        }
    }
}

@Composable
private fun FilterStrip(page: ScanPage, applyAll: Boolean) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(ScanFilter.entries.toList(), key = { it.name }) { f ->
            val sel = page.filter == f
            val thumb by produceState<Bitmap?>(null, page.key(f)) {
                value = ScanSession.preview(ctx, page, 200, f)
            }
            val border by animateColorAsState(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, label = "fb")
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(68.dp).clip(RoundedCornerShape(14.dp)).clickable {
                    if (applyAll) ScanSession.pages.forEach { it.filter = f } else page.filter = f
                    Prefs.defaultFilter = f
                },
            ) {
                Box(
                    Modifier.size(60.dp, 72.dp).clip(RoundedCornerShape(12.dp)).border(2.5.dp, border, RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    val t = thumb
                    if (t != null) Image(t.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                }
                Text(
                    f.label(s),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun ReviewAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp).width(54.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = tint)
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1, textAlign = TextAlign.Center)
    }
}
