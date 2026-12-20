@file:OptIn(ExperimentalMaterial3Api::class)

package com.naru.scanner.ui.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.Library
import com.naru.scanner.pdf.PageFit
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pdf.Thumbs
import com.naru.scanner.scan.rememberDocumentScanner
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.ui.common.DocThumb
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.IconBadge
import com.naru.scanner.ui.common.LogoMark
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.common.TextInputDialog
import com.naru.scanner.ui.openTool
import com.naru.scanner.util.copyFileToUri
import com.naru.scanner.util.formatDate
import com.naru.scanner.util.formatSize
import com.naru.scanner.util.shareFiles
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.timestamp
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun HomeScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var busyProgress by remember { mutableStateOf<Float?>(null) }

    val docs by produceState<List<File>?>(null, refresh) {
        value = withContext(Dispatchers.IO) { Library.list(ctx) }
    }

    val scan = rememberDocumentScanner { pages: List<Uri> ->
        busy = "بجهّز المستند…"
        busyProgress = 0f
        scope.launch {
            val out = Library.newFile(ctx, "مسح " + timestamp())
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    PdfOps.imagesToPdf(ctx, pages, out, PageFit.IMAGE) { d, t -> busyProgress = d.toFloat() / t }
                }.isSuccess
            }
            busy = null
            if (ok) nav.navigate(Routes.viewer(out)) else ctx.toast("حصلت مشكلة وأنا بحفظ المسح")
        }
    }

    val importPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            busy = "بستورد الملفات…"
            busyProgress = null
            scope.launch {
                val files = withContext(Dispatchers.IO) {
                    uris.mapNotNull { runCatching { Library.importUri(ctx, it) }.getOrNull() }
                }
                busy = null
                refresh++
                if (files.size == 1) nav.navigate(Routes.viewer(files[0]))
                else if (files.isEmpty()) ctx.toast("مقدرتش أستورد الملف")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LogoMark(34)
                        HGap(10)
                        Column {
                            Text("Naru Scanner", fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (tab == 0) "مستنداتك" else "كل الأدوات",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { importPdf.launch(arrayOf("application/pdf")) }) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = "استيراد PDF")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                NavigationBarItem(
                    selected = tab == 0, onClick = { tab = 0 },
                    icon = { Icon(Icons.Outlined.Description, null) }, label = { Text("مستنداتي") },
                )
                NavigationBarItem(
                    selected = tab == 1, onClick = { tab = 1 },
                    icon = { Icon(Icons.Outlined.Build, null) }, label = { Text("الأدوات") },
                )
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = scan,
                icon = { Icon(Icons.Outlined.CameraAlt, null) },
                text = { Text("مسح", fontWeight = FontWeight.Bold) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (tab == 0) {
                DocumentsTab(
                    docs = docs,
                    nav = nav,
                    onChanged = { Thumbs.invalidate(); refresh++ },
                    onScan = scan,
                    onImport = { importPdf.launch(arrayOf("application/pdf")) },
                )
            } else {
                ToolsTab(onTool = { t -> if (t == Tool.SCAN) scan() else nav.openTool(t, null) })
            }
        }
    }

    busy?.let { ProgressDialog(it, busyProgress) }
}

@Composable
private fun DocumentsTab(
    docs: List<File>?,
    nav: NavHostController,
    onChanged: () -> Unit,
    onScan: () -> Unit,
    onImport: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf<File?>(null) }
    var deleting by remember { mutableStateOf<File?>(null) }
    var exporting by remember { mutableStateOf<File?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val f = exporting
        exporting = null
        if (uri != null && f != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { ctx.copyFileToUri(f, uri) }.isSuccess }
                ctx.toast(if (ok) "اتحفظ على الجهاز" else "مقدرتش أحفظ الملف")
            }
        }
    }

    when {
        docs == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        docs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                title = "أهلاً بيك في Naru Scanner",
                body = "امسح أول مستند بالكاميرا، أو استورد ملف PDF من موبايلك.",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onScan) {
                        Icon(Icons.Outlined.CameraAlt, null); HGap(6); Text("امسح مستند")
                    }
                    OutlinedButton(onClick = onImport) {
                        Icon(Icons.Outlined.FolderOpen, null); HGap(6); Text("استورد PDF")
                    }
                }
            }
        }
        else -> {
            val shown = if (query.isBlank()) docs else docs.filter { it.name.contains(query.trim(), ignoreCase = true) }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("دوّر في مستنداتك") },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, null) }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.extraLarge,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                item {
                    Text(
                        "${shown.size} مستند",
                        Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(shown, key = { it.absolutePath + it.lastModified() }) { f ->
                    DocRow(
                        file = f,
                        onOpen = { nav.navigate(Routes.viewer(f)) },
                        onShare = { ctx.shareFiles(listOf(f)) },
                        onExport = { exporting = f; exportLauncher.launch(f.name) },
                        onRename = { renaming = f },
                        onDelete = { deleting = f },
                        onTool = { t -> nav.openTool(t, f) },
                    )
                    HorizontalDivider(Modifier.padding(start = 16.dp, end = 84.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }

    renaming?.let { f ->
        TextInputDialog(
            title = "إعادة تسمية",
            initial = stripPdf(f.name),
            label = "اسم المستند",
            onConfirm = { name ->
                renaming = null
                if (Library.rename(ctx, f, name) == null) ctx.toast("مقدرتش أغيّر الاسم")
                onChanged()
            },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { f ->
        ConfirmDialog(
            title = "حذف المستند؟",
            text = "«${stripPdf(f.name)}» هيتمسح نهائي ومش هينفع يرجع.",
            confirm = "حذف",
            destructive = true,
            onConfirm = {
                deleting = null
                f.delete()
                onChanged()
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun DocRow(
    file: File,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onTool: (Tool) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var pages by remember { mutableIntStateOf(-1) }
    var locked by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DocThumb(file, Modifier.size(56.dp, 74.dp), widthPx = 200) { t ->
            pages = t.pages
            locked = t.locked
        }
        HGap(14)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stripPdf(file.name), maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            val info = buildList {
                if (locked) add("محمي 🔒") else if (pages > 0) add("$pages صفحة")
                add(formatSize(file.length()))
            }.joinToString(" • ")
            Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Text(formatDate(file.lastModified()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "خيارات") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MenuItem("مشاركة", Icons.Outlined.Share) { menu = false; onShare() }
                MenuItem("حفظ على الجهاز", Icons.Outlined.SaveAlt) { menu = false; onExport() }
                MenuItem("إعادة تسمية", Icons.Outlined.Edit) { menu = false; onRename() }
                HorizontalDivider()
                MenuItem("كتابة وتوقيع", Icons.Outlined.Gesture) { menu = false; onTool(Tool.EDIT) }
                MenuItem("ترتيب الصفحات", Icons.Outlined.ViewModule) { menu = false; onTool(Tool.ORGANIZE) }
                MenuItem("استخراج الصور", Icons.Outlined.Collections) { menu = false; onTool(Tool.EXTRACT_IMAGES) }
                HorizontalDivider()
                MenuItem("حذف", Icons.Outlined.Delete, MaterialTheme.colorScheme.error) { menu = false; onDelete() }
            }
        }
    }
}

@Composable
fun MenuItem(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(text, color = tint) },
        leadingIcon = { Icon(icon, null, tint = tint) },
        onClick = onClick,
    )
}

@Composable
private fun ToolsTab(onTool: (Tool) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                "كل اللي محتاجه للـ PDF في مكان واحد",
                Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(Tool.entries.toList(), key = { it.id }) { t ->
            Card(
                onClick = { onTool(t) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = MaterialTheme.shapes.large,
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconBadge(t.icon)
                    Text(t.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Text(
                        t.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        minLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
