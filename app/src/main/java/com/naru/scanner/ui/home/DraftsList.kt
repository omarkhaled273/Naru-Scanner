@file:OptIn(ExperimentalFoundationApi::class)

package com.naru.scanner.ui.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.naru.scanner.data.Draft
import com.naru.scanner.data.DraftKind
import com.naru.scanner.data.Drafts
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.i18n.Str
import com.naru.scanner.settings.DocSort
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.TextInputDialog
import com.naru.scanner.ui.common.bouncyClick
import com.naru.scanner.util.formatDate
import com.naru.scanner.util.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun DraftKind.label(s: Str) = when (this) {
    DraftKind.SCAN -> s.draftScan
    DraftKind.ID -> s.draftCard
    DraftKind.EDIT -> s.draftEdit
}

private val DraftKind.icon: ImageVector
    get() = when (this) {
        DraftKind.SCAN -> Icons.Outlined.DocumentScanner
        DraftKind.ID -> Icons.Outlined.CreditCard
        DraftKind.EDIT -> Icons.Outlined.Edit
    }

/** كل المسودات: دوسة تكمّل منها، والقائمة لتغيير الاسم أو الحذف. */
@Composable
fun DraftsList(drafts: List<Draft>, grid: Boolean, sort: DocSort, searching: Boolean, onOpen: (Draft) -> Unit) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    var renaming by remember { mutableStateOf<Draft?>(null) }
    var deleting by remember { mutableStateOf<Draft?>(null) }
    val shown = remember(drafts, sort) {
        when (sort) {
            DocSort.DATE -> drafts.sortedByDescending { it.updated }
            DocSort.NAME -> drafts.sortedBy { it.name.lowercase() }
            DocSort.SIZE -> drafts.sortedByDescending { it.size }
        }
    }
    when {
        shown.isEmpty() -> Box(Modifier.fillMaxSize().padding(bottom = 110.dp), contentAlignment = Alignment.Center) {
            if (searching) Text(s.noResults, color = MaterialTheme.colorScheme.onSurfaceVariant) else EmptyState(s.draftsEmpty, s.draftsEmptyBody)
        }
        grid -> LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 130.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().testTag("draftsList"),
        ) {
            items(shown, key = { it.id }) { d ->
                Column(Modifier.bouncyClick(onLongClick = null) { onOpen(d) }.testTag("draft:" + d.name)) {
                    Box {
                        DraftThumb(d, Modifier.fillMaxWidth().aspectRatio(0.77f), 18)
                        Box(Modifier.align(Alignment.TopEnd)) { DraftMenu(Color(0xFF555555), { renaming = d }, { deleting = d }) }
                    }
                    Text(d.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    Text(
                        d.kind.label(s) + " • " + s.pages(d.pages), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
        }
        else -> LazyColumn(Modifier.fillMaxSize().testTag("draftsList"), contentPadding = PaddingValues(bottom = 130.dp)) {
            items(shown, key = { it.id }) { d ->
                val cs = MaterialTheme.colorScheme
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cs.surfaceContainer)
                        .bouncyClick(onLongClick = null) { onOpen(d) }.testTag("draft:" + d.name)
                        .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DraftThumb(d, Modifier.size(64.dp, 84.dp), 12)
                    HGap(14)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(d.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(d.kind.icon, null, Modifier.size(14.dp), tint = cs.primary)
                            HGap(4)
                            Text(d.kind.label(s), style = MaterialTheme.typography.labelMedium, color = cs.primary, maxLines = 1)
                            Text("  •  " + s.pages(d.pages) + "  •  " + formatSize(d.size), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(formatDate(d.updated), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
                    }
                    DraftMenu(cs.onSurfaceVariant, { renaming = d }, { deleting = d })
                }
            }
        }
    }
    renaming?.let { d ->
        TextInputDialog(
            title = s.rename, initial = d.name, label = s.fileName,
            onConfirm = { v -> renaming = null; if (v.isNotBlank()) Drafts.rename(ctx, d.id, v.trim()) }, onDismiss = { renaming = null },
        )
    }
    deleting?.let { d ->
        ConfirmDialog(
            title = s.deleteDraft, text = d.name + "\n" + s.deleteDraftBody, confirm = s.delete, destructive = true,
            onConfirm = { deleting = null; Drafts.delete(ctx, d.id) }, onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun DraftThumb(d: Draft, modifier: Modifier, corner: Int) {
    val b by produceState<Bitmap?>(null, d.id, d.updated) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(d.thumb.absolutePath) }.getOrNull() }
    }
    val shape = RoundedCornerShape(corner.dp)
    Box(modifier.clip(shape).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape), contentAlignment = Alignment.Center) {
        val x = b
        // البطاقة نايمة: تبان كلها، والباقي من أول الصفحة
        if (x != null) Image(
            x.asImageBitmap(), null, Modifier.matchParentSize().padding(if (x.width > x.height) 4.dp else 0.dp), alignment = Alignment.TopCenter.takeIf { x.width <= x.height } ?: Alignment.Center,
            contentScale = if (x.width > x.height) ContentScale.Fit else ContentScale.Crop, filterQuality = FilterQuality.High,
        ) else Icon(Icons.Outlined.EditNote, null, tint = Color(0xFFB0B0B0))
    }
}

@Composable
private fun DraftMenu(tint: Color, onRename: () -> Unit, onDelete: () -> Unit) {
    val s = LocalStr.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, s.moreTools, tint = tint) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuItem(s.rename, Icons.Outlined.Edit) { open = false; onRename() }
            MenuItem(s.delete, Icons.Outlined.Delete, MaterialTheme.colorScheme.error) { open = false; onDelete() }
        }
    }
}
