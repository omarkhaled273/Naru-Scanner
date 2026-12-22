package com.naru.scanner.ui.files

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.data.Trash
import com.naru.scanner.data.TrashItem
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.ui.common.DocThumb
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.util.formatSize
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun TrashScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    var refresh by remember { mutableIntStateOf(0) }
    val items by produceState<List<TrashItem>?>(null, refresh) { value = withContext(Dispatchers.IO) { Trash.list(ctx) } }
    var deleting by remember { mutableStateOf<TrashItem?>(null) }
    var emptying by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            NaruTopBar(title = s.tTrash, subtitle = s.tTrashSub, onBack = { nav.popBackStack() }) {
                if (!items.isNullOrEmpty()) IconButton(onClick = { emptying = true }) {
                    Icon(Icons.Outlined.DeleteSweep, s.emptyTrash, tint = MaterialTheme.colorScheme.error)
                }
            }
        },
    ) { pad ->
        val list = items
        when {
            list == null -> Box(Modifier.padding(pad))
            list.isEmpty() -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState(s.trashEmpty, s.trashEmptyBody) }
            else -> LazyColumn(
                Modifier.padding(pad).fillMaxSize(),
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(list, key = { it.file.name }) { t ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                            .testTag("trash:" + t.name).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DocThumb(t.file, Modifier.size(48.dp, 62.dp))
                        HGap(12)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(stripPdf(t.name), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                formatSize(t.file.length()) + "  •  " + s.daysLeft(t.daysLeft()),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = {
                            val f = Trash.restore(ctx, t)
                            ctx.toast(if (f != null) s.restored else s.cantSave)
                            PublicFolder.syncAsync(ctx)
                            refresh++
                        }) { Icon(Icons.Outlined.RestoreFromTrash, s.restoreFile, tint = MaterialTheme.colorScheme.primary) }
                        IconButton(onClick = { deleting = t }) { Icon(Icons.Outlined.DeleteForever, s.deleteForever, tint = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }

    deleting?.let { t ->
        ConfirmDialog(
            title = s.deleteForever, text = s.deleteForeverBody(stripPdf(t.name)), confirm = s.deleteForever, destructive = true,
            onConfirm = { deleting = null; Trash.delete(t); refresh++ }, onDismiss = { deleting = null },
        )
    }
    if (emptying) ConfirmDialog(
        title = s.emptyTrash, text = s.emptyTrashBody, confirm = s.emptyTrash, destructive = true,
        onConfirm = { emptying = false; Trash.empty(ctx); refresh++ }, onDismiss = { emptying = false },
    )
}
