@file:OptIn(ExperimentalFoundationApi::class)

package com.naru.scanner.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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

    val shown = remember(docs, query, sort) {
        val base = docs.orEmpty().filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
        when (sort) {
            DocSort.DATE -> base.sortedByDescending { it.lastModified() }
            DocSort.NAME -> base.sortedBy { it.name.lowercase() }
            DocSort.SIZE -> base.sortedByDescending { it.length() }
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        )
        when {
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
                Text(s.noResults, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            grid -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 130.dp),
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
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 130.dp)) {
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
    var pages by remember { mutableIntStateOf(-1) }
    var locked by remember { mutableStateOf(false) }
    val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent, label = "selbg")
    Row(
        modifier
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .bouncyClick(onLongClick = onLongClick, onClick = onOpen)
            .testTag("doc:" + f.name)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DocThumb(f, Modifier.size(58.dp, 76.dp), corner = 12) { pages = it.pages; locked = it.locked }
        HGap(14)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stripPdf(f.name), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (locked) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                    HGap(3)
                    Text(s.locked, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                } else if (pages > 0) {
                    Text(s.pages(pages), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                Text("  •  " + formatSize(f.length()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(formatDate(f.lastModified()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selecting) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { SelectMark(selected) }
        } else {
            DocMenuButton(f, actions)
        }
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
