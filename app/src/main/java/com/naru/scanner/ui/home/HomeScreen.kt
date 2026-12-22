@file:OptIn(ExperimentalMaterial3Api::class)

package com.naru.scanner.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.TextButton
import com.naru.scanner.settings.Prefs
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import com.naru.scanner.ads.NativeAdCard
import com.naru.scanner.pro.Pro
import com.naru.scanner.ui.common.ProBadge
import com.naru.scanner.ui.tool.ToolPrefill
import com.naru.scanner.util.shareFiles

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.common.DocThumb
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.IconBadge
import com.naru.scanner.ui.common.LogoMark
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.common.SectionHeader
import com.naru.scanner.ui.common.bouncyClick
import com.naru.scanner.ui.openTool
import com.naru.scanner.ui.theme.LocalExtras
import com.naru.scanner.util.formatDate
import com.naru.scanner.util.formatSize
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

@Composable
fun HomeScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }

    val docs by produceState<List<File>?>(null, refresh) {
        value = withContext(Dispatchers.IO) { Library.list(ctx) }
        PublicFolder.syncAsync(ctx)
    }

    // أندرويد 8/9: إذن التخزين عشان فولدر Naru Scanner
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) PublicFolder.syncAsync(ctx) }
    LaunchedEffect(Unit) {
        if (PublicFolder.needsLegacyPermission(ctx)) legacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    val importPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            importing = true
            scope.launch(Dispatchers.Main) {
                val files = withContext(Dispatchers.IO) { uris.mapNotNull { runCatching { Library.importUri(ctx, it) }.getOrNull() } }
                importing = false
                refresh++
                when {
                    files.size == 1 -> nav.navigate(Routes.viewer(files[0]))
                    files.isEmpty() -> ctx.toast(s.cantImport)
                }
            }
        }
    }
    val onImport = { importPdf.launch(arrayOf("application/pdf")) }
    val onScan = { nav.openTool(Tool.SCAN, null) }
    val actions = rememberDocActions(nav) { refresh++ }
    // تحديد أكتر من ملف في المستندات
    val selection = remember { mutableStateListOf<String>() }
    val selecting = selection.isNotEmpty() && tab == 1
    LaunchedEffect(tab) { if (tab != 1) selection.clear() }
    LaunchedEffect(docs) {
        val have = docs.orEmpty().map { it.absolutePath }.toSet()
        selection.retainAll { it in have }
    }
    BackHandler(enabled = selecting) { selection.clear() }
    val picked = { docs.orEmpty().filter { it.absolutePath in selection } }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = tab,
            transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(120)) },
            label = "tabs",
        ) { t ->
            when (t) {
                0 -> HomeTab(docs, nav, actions, onScan, onImport, onSeeAll = { tab = 1 })
                1 -> DocsTab(docs, nav, actions, onScan, onImport, selection)
                2 -> ToolsTab(onTool = { tool -> nav.openTool(tool, null) })
                else -> SettingsTab(onPro = { nav.navigate(Routes.PRO) }, onPrivacy = { nav.navigate(Routes.PRIVACY) })
            }
        }
        AnimatedContent(
            targetState = selecting,
            transitionSpec = { (slideInVertically { it } + fadeIn()) togetherWith (slideOutVertically { it } + fadeOut()) },
            modifier = Modifier.align(Alignment.BottomCenter),
            label = "bar",
        ) { sel ->
            if (sel) {
                SelectionBar(
                    count = selection.size,
                    onShare = { ctx.shareFiles(picked()) },
                    onMerge = {
                        val list = picked()
                        if (list.size < 2) ctx.toast(s.pickTwo) else {
                            ToolPrefill.set(list)
                            selection.clear()
                            nav.openTool(Tool.MERGE, null)
                        }
                    },
                    onFolder = { actions.moving = picked(); selection.clear() },
                    onVault = { actions.vault(picked()); selection.clear() },
                    onDelete = { actions.deletingMany = picked() },
                )
            } else {
                NaruBottomBar(tab = tab, onTab = { tab = it }, onScan = onScan, modifier = Modifier)
            }
        }
    }
    if (importing) ProgressDialog(s.importing, null)
}

/** شريط الأوامر تحت لما تحدد ملفات. */
@Composable
private fun SelectionBar(count: Int, onShare: () -> Unit, onMerge: () -> Unit, onFolder: () -> Unit, onVault: () -> Unit, onDelete: () -> Unit) {
    val s = LocalStr.current
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 14.dp,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 10.dp).height(70.dp),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            BarAction(s.share, Icons.Outlined.Share, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f), onShare)
            BarAction(s.mergeShort, Icons.AutoMirrored.Outlined.MergeType, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f).alpha(if (count >= 2) 1f else 0.45f), onMerge)
            BarAction(s.folder, Icons.Outlined.DriveFileMove, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f), onFolder)
            BarAction(s.tVault, Icons.Outlined.Shield, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f), onVault)
            BarAction(s.delete, Icons.Outlined.Delete, MaterialTheme.colorScheme.error, Modifier.weight(1f).testTag("deleteSelected"), onDelete)
        }
    }
}

@Composable
private fun BarAction(label: String, icon: ImageVector, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).bouncyClick(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(24.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun NaruBottomBar(tab: Int, onTab: (Int) -> Unit, onScan: () -> Unit, modifier: Modifier) {
    val s = LocalStr.current
    val extras = LocalExtras.current
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 14.dp,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth().padding(top = 22.dp).height(70.dp),
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                NavItem(s.tabHome, Icons.Outlined.Home, tab == 0, Modifier.weight(1f)) { onTab(0) }
                NavItem(s.navDocs, Icons.Outlined.Description, tab == 1, Modifier.weight(1f)) { onTab(1) }
                Spacer(Modifier.width(76.dp))
                NavItem(s.tabTools, Icons.Outlined.Build, tab == 2, Modifier.weight(1f)) { onTab(2) }
                NavItem(s.tabSettings, Icons.Outlined.Settings, tab == 3, Modifier.weight(1f)) { onTab(3) }
            }
        }
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .size(66.dp)
                .shadow(18.dp, CircleShape, ambientColor = extras.heroStart, spotColor = extras.heroStart)
                .clip(CircleShape)
                .background(extras.heroBrush)
                .border(3.dp, MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                .bouncyClick(onClick = onScan),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.CameraAlt, s.scan, tint = Color.White, modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
private fun NavItem(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, label = "nav",
    )
    val pill by animateDpAsState(if (selected) 52.dp else 0.dp, label = "pill")
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).bouncyClick(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.size(pill, 30.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)))
            Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
        }
        Text(label, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

// ───────────────────────── تبويب الرئيسية ─────────────────────────

@Composable
private fun HomeTab(
    docs: List<File>?,
    nav: NavHostController,
    actions: DocActions,
    onScan: () -> Unit,
    onImport: () -> Unit,
    onSeeAll: () -> Unit,
) {
    val s = LocalStr.current
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val quick = remember {
        listOf(Tool.ID_CARD, Tool.IMAGES_TO_PDF, Tool.EXTRACT_TEXT, Tool.SIGN, Tool.COMPRESS, Tool.MERGE, Tool.EDIT, Tool.PHOTOS_A4, Tool.EXTRACT_IMAGES, Tool.PROTECT, Tool.VAULT)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 130.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LogoMark(44)
                HGap(12)
                Column(Modifier.weight(1f)) {
                    Text(if (hour < 15) s.greetMorning else s.greetEvening, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(s.appName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                if (!Pro.active) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(0xFFFFB020), Color(0xFFFF7A3D))))
                            .bouncyClick { nav.navigate(Routes.PRO) }
                            .testTag("homePro"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.WorkspacePremium, s.proTitle, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
                IconButton(onClick = onImport) { Icon(Icons.Outlined.FolderOpen, s.importPdf) }
            }
        }
        item { HeroCard(docs, onScan, onImport) }
        item { SectionHeader(s.quickActions, Modifier.padding(top = 10.dp)) }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(quick, key = { it.id }) { t -> QuickAction(t) { nav.openTool(t, null) } }
            }
        }
        if (docs != null && docs.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.recent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { Prefs.homeList = !Prefs.homeList }) {
                        Icon(if (Prefs.homeList) Icons.Outlined.ViewModule else Icons.AutoMirrored.Outlined.ViewList, if (Prefs.homeList) s.gridView else s.showAsCards, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onSeeAll) { Text(s.seeAll, fontWeight = FontWeight.SemiBold) }
                }
            }
            if (Prefs.homeList) items(docs.take(5), key = { "r:" + it.absolutePath + it.lastModified() }) { f ->
                DocRow(f, actions) { nav.navigate(Routes.viewer(f)) }
            } else item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(docs.take(10), key = { it.absolutePath + it.lastModified() }) { f ->
                        RecentCard(f, actions) { nav.navigate(Routes.viewer(f)) }
                    }
                }
            }
        } else if (docs != null) {
            item {
                Box(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                    EmptyState(s.emptyTitle, s.emptyBody)
                }
            }
        }
        // إعلان Native واحد بس (النسخة المجانية)
        item { NativeAdCard(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) }
        item { FeatureCard { nav.openTool(Tool.EXTRACT_IMAGES, null) } }
    }
}

@Composable
private fun HeroCard(docs: List<File>?, onScan: () -> Unit, onImport: () -> Unit) {
    val s = LocalStr.current
    val extras = LocalExtras.current
    val beam = rememberInfiniteTransition(label = "beam")
    val y by beam.animateFloat(0.08f, 0.92f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Reverse), label = "y")
    Box(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .shadow(20.dp, RoundedCornerShape(30.dp), ambientColor = extras.heroStart, spotColor = extras.heroStart)
            .clip(RoundedCornerShape(30.dp))
            .background(extras.heroBrush),
    ) {
        // رسمة الورقة والشعاع اللي بيمسحها
        Canvas(Modifier.matchParentSize()) {
            drawCircle(Color.White.copy(alpha = 0.08f), radius = size.height * 0.9f, center = Offset(size.width * 0.95f, -size.height * 0.1f))
            drawCircle(Color.White.copy(alpha = 0.06f), radius = size.height * 0.5f, center = Offset(size.width * 0.05f, size.height * 1.05f))
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = 16.dp).size(62.dp, 82.dp).rotate(8f),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRoundRect(Color.White.copy(alpha = 0.95f), cornerRadius = CornerRadius(10.dp.toPx()))
                val lineColor = extras.heroStart.copy(alpha = 0.55f)
                for (i in 0 until 6) {
                    val ly = size.height * (0.2f + i * 0.12f)
                    val lw = if (i % 3 == 2) 0.45f else 0.7f
                    drawRoundRect(lineColor, topLeft = Offset(size.width * 0.15f, ly), size = Size(size.width * lw, 4.dp.toPx()), cornerRadius = CornerRadius(2.dp.toPx()))
                }
                val by = size.height * y
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, extras.accent.copy(alpha = 0.55f), Color.Transparent), startY = by - 14.dp.toPx(), endY = by + 14.dp.toPx()),
                    topLeft = Offset(-6.dp.toPx(), by - 14.dp.toPx()), size = Size(size.width + 12.dp.toPx(), 28.dp.toPx()),
                )
                drawRect(Color.White, topLeft = Offset(-6.dp.toPx(), by - 1.dp.toPx()), size = Size(size.width + 12.dp.toPx(), 2.dp.toPx()))
            }
        }
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(s.heroTitle, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 76.dp))
            Text(s.heroBody, color = Color.White.copy(alpha = 0.86f), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 76.dp))
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Color.White).bouncyClick(onClick = onScan).padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.CameraAlt, null, tint = extras.heroStart, modifier = Modifier.size(20.dp))
                    HGap(8)
                    Text(s.scanDoc, color = Color(0xFF1A1A1E), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
                Box(
                    Modifier.size(46.dp).clip(CircleShape).border(1.5.dp, Color.White.copy(alpha = 0.8f), CircleShape)
                        .bouncyClick(onClick = onImport),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.FolderOpen, s.importPdf, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
            if (!docs.isNullOrEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    StatChip("${docs.size}", s.docsLabel(docs.size))
                    StatChip(formatSize(docs.sumOf { it.length() }), s.storageLabel)
                }
            }
        }
    }
}

@Composable
private fun StatChip(value: String, label: String) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        HGap(4)
        Text(label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun QuickAction(t: Tool, onClick: () -> Unit) {
    val s = LocalStr.current
    Column(
        Modifier.width(78.dp).clip(RoundedCornerShape(20.dp)).bouncyClick(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(60.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            IconBadge(t.icon, t.tint, 44)
            if (t.pro && !Pro.active) ProBadge(Modifier.align(Alignment.TopEnd).padding(2.dp))
        }
        Text(
            t.title(s), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun RecentCard(f: File, actions: DocActions, onOpen: () -> Unit) {
    var pages by remember { mutableIntStateOf(0) }
    val s = LocalStr.current
    Column(Modifier.width(136.dp).bouncyClick(onClick = onOpen)) {
        Box {
            DocThumb(
                f,
                Modifier.size(136.dp, 176.dp).shadow(8.dp, RoundedCornerShape(18.dp)),
                corner = 18,
            ) { pages = it.pages }
            Box(Modifier.align(Alignment.TopEnd)) { DocMenuButton(f, actions, tint = Color(0xFF555555)) }
            if (pages > 0) {
                Surface(
                    color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(50),
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                ) {
                    Text(s.pages(pages), color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
        }
        Text(stripPdf(f.name), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(formatDate(f.lastModified()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun FeatureCard(onClick: () -> Unit) {
    val s = LocalStr.current
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 18.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .bouncyClick(onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(Icons.Outlined.AutoAwesome, MaterialTheme.colorScheme.primary, 48)
        HGap(14)
        Column(Modifier.weight(1f)) {
            Text(s.tExtract, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(s.origImagesBody, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f), maxLines = 3)
        }
    }
}
