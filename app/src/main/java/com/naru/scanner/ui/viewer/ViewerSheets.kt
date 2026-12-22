@file:OptIn(ExperimentalMaterial3Api::class)

package com.naru.scanner.ui.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.pro.Pro
import com.naru.scanner.ui.common.ChoiceChips
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.IconBadge
import com.naru.scanner.ui.common.ProBadge

/** أمر في لوحة الأدوات. */
class SheetAction(val label: String, val icon: ImageVector, val tint: Color, val pro: Boolean = false, val onClick: () -> Unit)

/** لوحة أدوات الملف: كروت ملوّنة متقسّمة مجموعات. */
@Composable
fun ToolsSheet(groups: List<Pair<String, List<SheetAction>>>, onDismiss: () -> Unit) {
    val s = LocalStr.current
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp,
    ) {
        Column(
            Modifier.fillMaxWidth().testTag("toolsSheet").verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(s.vTools, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
            groups.forEach { (title, list) ->
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp))
                list.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { a -> ActionCard(a, Modifier.weight(1f)) }
                        repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionCard(a: SheetAction, modifier: Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = a.onClick),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconBadge(a.icon, a.tint, 44)
            Text(
                a.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (a.pro && !Pro.active) ProBadge(Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

/** تصدير: قائمة اختيارات بشرح بسيط. */
@Composable
fun ExportSheet(title: String, items: List<Pair<SheetAction, String>>, onDismiss: () -> Unit, note: String? = null, header: @Composable () -> Unit = {}) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp,
    ) {
        Column(
            Modifier.fillMaxWidth().testTag("exportSheet").verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            header()
            items.forEach { (a, sub) ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = a.onClick).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBadge(a.icon, a.tint, 42)
                    HGap(12)
                    Column(Modifier.weight(1f)) {
                        Text(a.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (a.pro && !Pro.active) ProBadge()
                }
            }
        }
    }
}

/** كل الصفحات كصور مصغّرة + العلامات المرجعية. */
@Composable
fun PagesSheet(session: PdfSession, current: Int, bookmarks: Set<Int>, night: Boolean, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val s = LocalStr.current
    var marks by remember { mutableStateOf(false) }
    val pages = if (marks) bookmarks.sorted() else (0 until session.pageCount).toList()
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth().testTag("pagesSheet").navigationBarsPadding()) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                ChoiceChips(listOf(false to s.vPages + " (${session.pageCount})", true to s.vBookmarks + " (${bookmarks.size})"), marks) { marks = it }
            }
            if (pages.isEmpty()) {
                Text(s.vNoBookmarks, Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else LazyVerticalGrid(
                columns = GridCells.Fixed(3), state = rememberLazyGridState(if (marks) 0 else (current - 3).coerceAtLeast(0)),
                contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
            ) {
                items(pages, key = { it }) { i ->
                    val b by produceState<Bitmap?>(null, i) { value = session.render(i, 260) }
                    val on = i == current
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { onPick(i) }.testTag("page$i")) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(0.74f).clip(RoundedCornerShape(12.dp)).background(if (night) nightPaper else Color.White)
                                .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val x = b
                            if (x != null) Image(x.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = if (night) nightFilter else null)
                            else CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            if (i in bookmarks) Icon(Icons.Outlined.Bookmark, null, Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Text(
                            "${i + 1}", style = MaterialTheme.typography.labelMedium, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp).width(40.dp), textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}
