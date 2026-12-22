@file:OptIn(ExperimentalFoundationApi::class)

package com.naru.scanner.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.naru.scanner.ui.common.TextInputDialog
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.data.Draft
import com.naru.scanner.data.Drafts
import com.naru.scanner.data.FileMeta
import com.naru.scanner.ui.openDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.state.ToggleableState
import com.naru.scanner.ads.Ads
import com.naru.scanner.ads.NativeAdCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.settings.DocSort
import com.naru.scanner.settings.Prefs
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.common.DocThumb
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.bouncyClick
import com.naru.scanner.util.formatDate
import com.naru.scanner.util.formatSize
import com.naru.scanner.util.stripPdf
import java.io.File

@Composable
fun DocsTab(
    docs: List<File>?,
    nav: NavHostController,
    actions: DocActions,
    onScan: () -> Unit,
    onImport: () -> Unit,
    selection: SnapshotStateList<String> = remember { mutableStateListOf() },
) {
    val s = LocalStr.current
    val selecting = selection.isNotEmpty()
    fun toggle(f: File) {
        val p = f.absolutePath
        if (p in selection) selection.remove(p) else selection.add(p)
    }
    var query by rememberSaveable { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }
    val sort = Prefs.sort
    val grid = Prefs.grid

    // الفولدر المعروض (null = الكل)
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    val meta = FileMeta.version
    val folders = remember(meta) { FileMeta.folders() }
    // المسودات: زرار جنب "الكل" بيعرضها لوحدها
    val ctx = LocalContext.current
    var showDrafts by rememberSaveable { mutableStateOf(false) }
    val drafts by produceState(emptyList<Draft>(), Drafts.version) { value = withContext(Dispatchers.IO) { Drafts.list(ctx) } }
    LaunchedEffect(folders) { if (folder != null && folder !in folders) folder = null }
    val shown = remember(docs, query, sort, folder, meta) {
        val base = docs.orEmpty().filter { (query.isBlank() || it.name.contains(query.trim(), ignoreCase = true)) && (folder == null || FileMeta.folder(it.name) == folder) }
        when (sort) {
            DocSort.DATE -> base.sortedByDescending { it.lastModified() }
            DocSort.NAME -> base.sortedBy { it.name.lowercase() }
            DocSort.SIZE -> base.sortedByDescending { it.length() }
        }
    }

    // تغيير الفولدر أو الترتيب بيرجّع القائمة لأولها
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    var lastView by remember { mutableStateOf(folder to sort) }
    LaunchedEffect(folder, sort) {
        if (lastView != folder to sort) {
            lastView = folder to sort
            listState.scrollToItem(0)
            gridState.scrollToItem(0)
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (selecting) {
            SelectionHeader(selection.size, shown.size, shown.all { it.absolutePath in selection }, onAll = { all ->
                if (all) shown.forEach { if (it.absolutePath !in selection) selection.add(it.absolutePath) }
                else selection.clear()
            }, onClose = { selection.clear() })
        } else Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 6.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(s.tabDocs, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(s.docs(docs?.size ?: 0), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, s.sortBy) }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    listOf(DocSort.DATE to s.sortDate, DocSort.NAME to s.sortName, DocSort.SIZE to s.sortSize).forEach { (v, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            leadingIcon = { if (v == sort) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) },
                            onClick = { Prefs.sort = v; sortMenu = false },
                        )
                    }
                }
            }
            IconButton(onClick = { Prefs.grid = !grid }) {
                Icon(if (grid) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.ViewModule, if (grid) s.listView else s.gridView)
            }
            IconButton(onClick = onImport) { Icon(Icons.Outlined.FolderOpen, s.importPdf) }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(s.search) },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, null) } },
            singleLine = true,
            shape = RoundedCornerShape(50),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
        )
        if (docs != null && (docs.isNotEmpty() || drafts.isNotEmpty() || showDrafts)) {
            FolderChips(folders, if (showDrafts) NO_FOLDER else folder, docs, drafts.size, onDrafts = { selection.clear(); showDrafts = !showDrafts }) { showDrafts = false; folder = it }
        }
        when {
            showDrafts -> DraftsList(drafts.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }, grid, sort, searching = query.isNotBlank()) { nav.openDraft(it) }
            docs == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            docs.isEmpty() -> Box(Modifier.fillMaxSize().padding(bottom = 110.dp), contentAlignment = Alignment.Center) {
                EmptyState(s.emptyTitle, s.emptyBody) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onScan) { Icon(Icons.Outlined.CameraAlt, null); HGap(6); Text(s.scanDoc) }
                        OutlinedButton(onClick = onImport) { Icon(Icons.Outlined.FolderOpen, null); HGap(6); Text(s.importPdf) }
                    }
                }
            }
            shown.isEmpty() -> Box(Modifier.fillMaxSize().padding(bottom = 110.dp), contentAlignment = Alignment.Center) {
                if (query.isBlank() && folder != null) EmptyState(s.folderEmpty, s.folderEmptyBody) else Text(s.noResults, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            grid -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = gridState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 130.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.size(1.dp)) }
                // الإعلان بعد أول صفّين (عرض الشاشة كله)
                val cut = minOf(4, shown.size)
                listOf(shown.subList(0, cut), shown.subList(cut, shown.size)).forEachIndexed { part, list ->
                    if (part == 1 && Ads.enabled && !selecting) item(span = { GridItemSpan(maxLineSpan) }, key = "ad") { NativeAdCard() }
                    items(list, key = { f -> f.absolutePath + f.lastModified() }) { f ->
                        DocGridCard(
                            f, actions, Modifier.animateItemPlacement(),
                            selecting = selecting, selected = f.absolutePath in selection, onLongClick = { toggle(f) },
                        ) { if (selecting) toggle(f) else nav.navigate(Routes.viewer(f)) }
                    }
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize().testTag("docsList"), state = listState, contentPadding = PaddingValues(bottom = 130.dp)) {
                itemsIndexed(shown, key = { _, f -> f.absolutePath + f.lastModified() }) { i, f ->
                    DocRow(
                        f, actions, Modifier.animateItemPlacement(),
                        selecting = selecting, selected = f.absolutePath in selection, onLongClick = { toggle(f) },
                    ) { if (selecting) toggle(f) else nav.navigate(Routes.viewer(f)) }
                    if (i == 2 && !selecting) NativeAdCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
                if (shown.size < 3 && !selecting) item(key = "ad") { NativeAdCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
            }
        }
    }
}

/** قيمة مش ممكن تبقى اسم فولدر: معناها إن المعروض هو المسودات. */
private const val NO_FOLDER = "\u0000drafts"

/** فولدرات فوق القائمة: الكل + كل فولدر + جديد. دوسة مطوّلة على الفولدر = تغيير اسم أو حذف. */
@Composable
private fun FolderChips(folders: List<String>, current: String?, docs: List<File>, drafts: Int, onDrafts: () -> Unit, onPick: (String?) -> Unit) {
    val s = LocalStr.current
    var creating by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val counts = remember(docs, FileMeta.version) { docs.groupingBy { FileMeta.folder(it.name) ?: "" }.eachCount() }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp),
    ) {
        item(key = "all") { Chip(s.allFiles, docs.size, current == null, onLong = null) { onPick(null) } }
        item(key = "drafts") {
            Box(Modifier.testTag("drafts")) { Chip(s.drafts, drafts, current == NO_FOLDER, onLong = null, icon = Icons.Outlined.EditNote, onClick = onDrafts) }
        }
        items(folders, key = { "f:$it" }) { f ->
            Box {
                Chip(FileMeta.label(f), counts[f] ?: 0, current == f, onLong = { menuFor = f }) { onPick(if (current == f) null else f) }
                DropdownMenu(expanded = menuFor == f, onDismissRequest = { menuFor = null }) {
                    MenuItem(s.renameFolder, Icons.Outlined.Edit) { menuFor = null; renaming = f }
                    MenuItem(s.deleteFolder, Icons.Outlined.Delete, MaterialTheme.colorScheme.error) { menuFor = null; deleting = f }
                }
            }
        }
        item(key = "new") {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).clickable { creating = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.CreateNewFolder, s.newFolder, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.primary) }
        }
    }
    if (creating) TextInputDialog(title = s.newFolder, label = s.folderName, onConfirm = { creating = false; FileMeta.addFolder(it.trim()) }, onDismiss = { creating = false })
    renaming?.let { f ->
        TextInputDialog(title = s.renameFolder, initial = FileMeta.label(f), label = s.folderName, onConfirm = { renaming = null; FileMeta.renameFolder(f, it); if (current == f) onPick(FileMeta.canonical(it).ifEmpty { f }) }, onDismiss = { renaming = null })
    }
    deleting?.let { f ->
        ConfirmDialog(title = s.deleteFolder, text = s.deleteFolderBody, confirm = s.delete, destructive = true, onConfirm = { deleting = null; FileMeta.deleteFolder(f); onPick(null) }, onDismiss = { deleting = null })
    }
}

@Composable
private fun Chip(label: String, count: Int, on: Boolean, onLong: (() -> Unit)?, icon: ImageVector? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) cs.primary else cs.surfaceContainer)
            .combinedClickable(onLongClick = onLong, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = if (on) cs.onPrimary else cs.primary); HGap(6) }
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) cs.onPrimary else cs.onSurface, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        if (count > 0) HGap(6)
        if (count > 0) Text("$count", style = MaterialTheme.typography.labelMedium, color = (if (on) cs.onPrimary else cs.onSurfaceVariant).copy(alpha = 0.8f))
    }
}

/** كارت عرضي: صورة أول صفحة + الاسم + التفاصيل + وصلت لفين في القراءة. */
@Composable
fun DocRow(
    f: File,
    actions: DocActions,
    modifier: Modifier = Modifier,
    selecting: Boolean = false,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onOpen: () -> Unit,
) {
    val s = LocalStr.current
    val cs = MaterialTheme.colorScheme
    var pages by remember { mutableIntStateOf(-1) }
    var locked by remember { mutableStateOf(false) }
    val bg by animateColorAsState(if (selected) cs.primary.copy(alpha = 0.16f) else cs.surfaceContainer, label = "selbg")
    val read = remember(f.name, FileMeta.version) { FileMeta.progress(f.name) }
    val folder = remember(f.name, FileMeta.version) { FileMeta.folder(f.name) }?.let { FileMeta.label(it) }
    Row(
        modifier
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(bg)
            .border(1.5.dp, if (selected) cs.primary else Color.Transparent, RoundedCornerShape(22.dp))
            .bouncyClick(onLongClick = onLongClick, onClick = onOpen)
            .testTag("doc:" + f.name)
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DocThumb(f, Modifier.size(64.dp, 84.dp), corner = 12) { pages = it.pages; locked = it.locked }
        HGap(14)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stripPdf(f.name), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (locked) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(13.dp), tint = cs.primary)
                    HGap(3)
                    Text(s.locked, style = MaterialTheme.typography.labelMedium, color = cs.primary)
                } else if (pages > 0) {
                    Text(s.pages(pages), style = MaterialTheme.typography.labelMedium, color = cs.primary)
                }
                Text("  •  " + formatSize(f.length()), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1)
                if (folder != null) {
                    HGap(8)
                    Icon(Icons.Outlined.Folder, null, Modifier.size(13.dp), tint = cs.onSurfaceVariant)
                    HGap(3)
                    Text(folder, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(formatDate(f.lastModified()), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
            if (read != null && read.pages > 1 && !locked) ReadingBar(read.page + 1, read.pages)
        }
        if (selecting) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { SelectMark(selected) }
        } else {
            DocMenuButton(f, actions)
        }
    }
}

/** شريط القراءة: وصلت لصفحة كام. */
@Composable
fun ReadingBar(page: Int, pages: Int) {
    val s = LocalStr.current
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(50)).background(cs.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth((page.toFloat() / pages).coerceIn(0f, 1f)).height(5.dp).clip(RoundedCornerShape(50)).background(cs.primary))
        }
        HGap(8)
        Text(s.readPage(page, pages), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun DocGridCard(
    f: File,
    actions: DocActions,
    modifier: Modifier = Modifier,
    selecting: Boolean = false,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onOpen: () -> Unit,
) {
    val s = LocalStr.current
    var pages by remember { mutableIntStateOf(-1) }
    Column(modifier.bouncyClick(onLongClick = onLongClick, onClick = onOpen).testTag("doc:" + f.name)) {
        Box {
            DocThumb(
                f,
                Modifier.fillMaxWidth().aspectRatio(0.77f)
                    .border(if (selected) 3.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(18.dp)),
                corner = 18,
            ) { pages = it.pages }
            if (selected) Box(Modifier.matchParentSize().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)))
            if (selecting) {
                Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { SelectMark(selected) }
            } else {
                Box(Modifier.align(Alignment.TopEnd)) { DocMenuButton(f, actions, tint = Color(0xFF555555)) }
            }
        }
        Text(stripPdf(f.name), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(
            (if (pages > 0) s.pages(pages) + " • " else "") + formatSize(f.length()),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
    }
}

/** دايرة التحديد (فاضية أو عليها ✓). */
@Composable
fun SelectMark(selected: Boolean) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(24.dp).clip(CircleShape)
            .background(if (selected) cs.primary else Color.White.copy(alpha = 0.9f))
            .border(2.dp, if (selected) cs.primary else cs.outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Outlined.Check, null, tint = cs.onPrimary, modifier = Modifier.size(16.dp))
    }
}

/** فوق: مربع "تحديد الكل" + عدد المحدد + ✕. */
@Composable
private fun SelectionHeader(count: Int, total: Int, all: Boolean, onAll: (Boolean) -> Unit, onClose: () -> Unit) {
    val s = LocalStr.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 6.dp, end = 6.dp, top = 8.dp).height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, s.cancelSelection) }
        Text(s.selectedN(count), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Row(
            Modifier.clip(RoundedCornerShape(50)).clickable { onAll(!all) }.padding(end = 12.dp).testTag("selectAll"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TriStateCheckbox(
                state = when {
                    all && total > 0 -> ToggleableState.On
                    count > 0 -> ToggleableState.Indeterminate
                    else -> ToggleableState.Off
                },
                onClick = { onAll(!all) },
            )
            Text(s.selectAll, style = MaterialTheme.typography.labelLarge)
        }
    }
}
