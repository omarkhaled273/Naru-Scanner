package com.naru.scanner.ui.common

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.naru.scanner.data.Library
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.util.formatDate
import com.naru.scanner.util.formatSize
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** اختيار ملف (أو كذا ملف) من المستندات أو من الجهاز. */
@Composable
fun DocPicker(
    multi: Boolean,
    hint: String,
    onPicked: (List<File>) -> Unit,
    modifier: Modifier = Modifier,
    device: Boolean = true,
) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val docs by produceState<List<File>?>(null) {
        value = withContext(Dispatchers.IO) { Library.list(ctx) }
    }
    val checked = remember { mutableStateListOf<File>() }

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        busy = true
        scope.launch(Dispatchers.Main) {
            val files = withContext(Dispatchers.IO) {
                uris.mapNotNull { runCatching { Library.pickToWork(ctx, it) }.getOrNull() }
            }
            busy = false
            if (files.isEmpty()) ctx.toast(s.cantOpen) else onPicked(if (multi) checked.toList() + files else files)
        }
    }

    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importUris(listOf(uri))
    }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        importUris(uris)
    }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (device) OutlinedButton(
                onClick = { if (multi) pickMany.launch(arrayOf("application/pdf")) else pickOne.launch(arrayOf("application/pdf")) },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                enabled = !busy,
            ) {
                Icon(Icons.Outlined.FolderOpen, null)
                HGap()
                Text(if (multi) s.fromDeviceMany else s.fromDevice)
            }
            if (device) Text(s.orFromDocs, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Box(Modifier.weight(1f)) {
            val list = docs
            when {
                list == null || busy -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                list.isEmpty() -> Text(
                    s.noDocsYet,
                    Modifier.align(Alignment.Center).padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(list, key = { it.absolutePath }) { f ->
                        val isChecked = f in checked
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (multi) {
                                        if (isChecked) checked.remove(f) else checked.add(f)
                                    } else onPicked(listOf(f))
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DocThumb(f, Modifier.size(44.dp, 58.dp))
                            HGap(12)
                            Column(Modifier.weight(1f)) {
                                Text(stripPdf(f.name), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                Text(
                                    formatSize(f.length()) + " • " + formatDate(f.lastModified()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (multi) {
                                Checkbox(checked = isChecked, onCheckedChange = {
                                    if (isChecked) checked.remove(f) else checked.add(f)
                                })
                            }
                        }
                    }
                }
            }
            if (multi && checked.isNotEmpty()) {
                Button(
                    onClick = { onPicked(checked.toList()) },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
                ) { Text(s.nextN(checked.size)) }
            }
        }
    }
}
