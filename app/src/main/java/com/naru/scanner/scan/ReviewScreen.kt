@file:OptIn(ExperimentalFoundationApi::class)

package com.naru.scanner.scan

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.RotateRight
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
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.common.ZoomState
import com.naru.scanner.ui.common.zoomable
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
    var askDiscard by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    LaunchedEffect(pages.size) {
        if (pages.isEmpty() && !finished) nav.popBackStack()
        else if (pager.currentPage >= pages.size) pager.scrollToPage(pages.size - 1)
    }
    val current = pages.getOrNull(pager.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))

    fun finishTo(route: String) {
        finished = true
        nav.navigate(route) { popUpTo(Routes.HOME) }
        ScanSession.clear(ctx)
    }

    fun savePdf() {
        saving = 0f
        scope.launch(Dispatchers.Main) {
            val r = runCatching { ScanSession.savePdf(ctx, s.scanName + " " + prettyStamp()) { saving = it } }
            saving = null
            r.onSuccess { finishTo(Routes.viewer(it)) }.onFailure { ctx.toast(s.problemWith(it.message ?: "")) }
        }
    }

    fun saveImages() {
        saving = 0f
        scope.launch(Dispatchers.Main) {
            val folder = s.scanName + " " + prettyStamp()
            val r = runCatching { ScanSession.saveImages(ctx, folder) { saving = it } }
            saving = null
            r.onSuccess {
                ctx.toast(s.imagesSaved(it, MediaSaver.displayPath(folder)))
                finished = true
                nav.popBackStack(Routes.HOME, inclusive = false)
                ScanSession.clear(ctx)
            }.onFailure { ctx.toast(s.problemWith(it.message ?: "")) }
        }
    }

    BackHandler { nav.popBackStack() }

    Scaffold(
        topBar = {
            NaruTopBar(
                title = s.review,
                subtitle = s.scanPages(pages.size),
                onBack = { nav.popBackStack() },
            ) {
                Button(
                    onClick = { savePdf() },
                    enabled = pages.isNotEmpty() && saving == null,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier = Modifier.padding(end = 8.dp),
                ) {
                    Icon(Icons.Outlined.PictureAsPdf, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s.savePdf, fontWeight = FontWeight.Bold)
                }
            }
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 10.dp, bottom = 6.dp)) {
                    if (current != null) FilterStrip(current, applyAll)
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(s.applyAll, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        Switch(checked = applyAll, onCheckedChange = { applyAll = it })
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ReviewAction(s.crop, Icons.Outlined.Crop) { current?.let { nav.navigate("crop/${it.id}") } }
                        ReviewAction(s.rotate, Icons.Outlined.RotateRight) {
                            current?.let { it.rotation = (it.rotation + 90) % 360; it.version++ }
                        }
                        ReviewAction(s.retake, Icons.Outlined.Replay) {
                            current?.let { ScanSession.retakeId = it.id; nav.popBackStack() }
                        }
                        ReviewAction(s.addPage, Icons.Outlined.AddAPhoto) { ScanSession.retakeId = null; nav.popBackStack() }
                        ReviewAction(s.saveImages, Icons.Outlined.Collections) { saveImages() }
                        ReviewAction(s.delete, Icons.Outlined.Delete, MaterialTheme.colorScheme.error) {
                            current?.let { p -> pages.remove(p) }
                        }
                    }
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
            HorizontalPager(
                state = pager,
                contentPadding = PaddingValues(horizontal = 36.dp, vertical = 18.dp),
                pageSpacing = 16.dp,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                key = { i -> pages.getOrNull(i)?.id ?: i },
            ) { i ->
                val p = pages.getOrNull(i)
                if (p != null) PagePreview(p, i + 1)
            }
            // نقط الصفحات
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.Center) {
                val n = pages.size
                if (n in 2..20) repeat(n) { i ->
                    val sel = i == pager.currentPage
                    val w by animateDpAsState(if (sel) 18.dp else 6.dp, label = "dot")
                    val c by animateColorAsState(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, label = "dotc")
                    Box(Modifier.padding(horizontal = 3.dp).size(w, 6.dp).clip(CircleShape).background(c))
                }
            }
        }
    }

    saving?.let { ProgressDialog(s.processing, it, "${(it * 100).toInt()}%") }
    if (askDiscard) {
        ConfirmDialog(
            title = s.discardScanTitle, text = s.discardScanBody, confirm = s.discard, destructive = true,
            onConfirm = { askDiscard = false; finished = true; nav.popBackStack(Routes.HOME, false); ScanSession.clear(ctx) },
            onDismiss = { askDiscard = false },
        )
    }
}

@Composable
private fun PagePreview(p: ScanPage, n: Int) {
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
            Text("$n", color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))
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
            val thumb by produceState<Bitmap?>(null, page.id, page.version, page.rotation, f) {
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
