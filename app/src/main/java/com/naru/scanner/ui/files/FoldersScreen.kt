package com.naru.scanner.ui.files

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.DeviceFolders
import com.naru.scanner.data.DevicePdf
import com.naru.scanner.data.Library
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.IconBadge
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.util.formatDate
import com.naru.scanner.util.formatSize
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** كل ملفات PDF في فولدرات الموبايل اللي المستخدم سمح بيها. */
@Composable
fun FoldersScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var opening by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val folders = remember(refresh) { DeviceFolders.saved(ctx) }
    val files by produceState<List<DevicePdf>?>(null, refresh) {
        value = null
        value = withContext(Dispatchers.IO) { folders.flatMap { DeviceFolders.scan(ctx, it) }.distinctBy { it.uri }.sortedByDescending { it.modified } }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) { DeviceFolders.add(ctx, uri); refresh++ }
    }

    fun open(p: DevicePdf) {
        opening = true
        scope.launch(Dispatchers.Main) {
            val f = withContext(Dispatchers.IO) { runCatching { Library.openExternal(ctx, p.uri) }.getOrNull() }
            opening = false
            if (f != null) nav.navigate(Routes.viewer(f)) else ctx.toast(s.cantOpen)
        }
    }

    Scaffold(
        topBar = {
            NaruTopBar(title = s.tFind, subtitle = files?.takeIf { folders.isNotEmpty() }?.let { s.docs(it.size) } ?: s.tFindSub, onBack = { nav.popBackStack() }) {
                if (folders.isNotEmpty()) IconButton(onClick = { pick.launch(null) }) { Icon(Icons.Outlined.CreateNewFolder, s.pickFolder) }
            }
        },
    ) { pad ->
        if (folders.isEmpty()) {
            Column(
                Modifier.padding(pad).fillMaxSize().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            ) {
                IconBadge(Icons.Outlined.CreateNewFolder, MaterialTheme.colorScheme.primary, 84)
                Text(s.pickFolder, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(s.foldersHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Button(onClick = { pick.launch(null) }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(s.pickFolder, fontWeight = FontWeight.Bold) }
                Text(s.folderBlocked, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            return@Scaffold
        }
        val shown = files?.filter { query.isBlank() || it.name.contains(query.trim(), true) }
        Column(Modifier.padding(pad).fillMaxSize()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(folders) { t ->
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(DeviceFolders.label(t), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        IconButton(onClick = { DeviceFolders.remove(ctx, t); refresh++ }, modifier = Modifier.size(38.dp)) { Icon(Icons.Outlined.Close, s.remove, Modifier.size(16.dp)) }
                    }
                }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, shape = RoundedCornerShape(50),
                placeholder = { Text(s.search) }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            )
            when {
                shown == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                shown.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(if (query.isBlank()) s.foldersNone else s.noResults, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                else -> LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shown, key = { it.uri.toString() }) { p ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { open(p) }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconBadge(Icons.Outlined.PictureAsPdf, MaterialTheme.colorScheme.primary, 44)
                            HGap(12)
                            Column(Modifier.weight(1f)) {
                                Text(stripPdf(p.name), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    p.folder + "  •  " + formatSize(p.size) + (if (p.modified > 0) "  •  " + formatDate(p.modified) else ""),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (opening) ProgressDialog(s.working, null)
}
