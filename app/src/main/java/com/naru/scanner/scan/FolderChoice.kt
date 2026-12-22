package com.naru.scanner.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.naru.scanner.data.FileMeta
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.TextInputDialog

/**
 * سطر التصنيف في شاشة الحفظ: المستخدم هو اللي بيحدد (فاتورة، عقد…).
 * البرنامج بيعلّم على اقتراحه بس، ودوسة تانية على المختار بتشيله.
 */
@Composable
fun FolderChoice() {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val cs = MaterialTheme.colorScheme
    var reading by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val folders = remember(FileMeta.version) { FileMeta.folders() }
    val current = ScanSession.folder

    LaunchedEffect(Unit) {
        reading = true
        ScanSession.guessFolder(ctx)
        reading = false
    }

    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(s.category, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            HGap(10)
            val auto = current != null && current == ScanSession.suggested
            when {
                reading && current == null -> {
                    CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp)
                    HGap(6)
                    Text(s.categoryReading, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
                }
                auto -> Text(s.categorySuggested, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            folders.forEach { f ->
                val on = f == current
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(if (on) cs.primary else cs.surfaceContainerHighest)
                        .clickable { ScanSession.pickFolder(if (on) null else f) }.padding(horizontal = 14.dp, vertical = 9.dp).testTag("cat:$f"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (on) { Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = cs.onPrimary); HGap(5) }
                    Text(FileMeta.label(f), style = MaterialTheme.typography.labelLarge, color = if (on) cs.onPrimary else cs.onSurface, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                }
            }
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(cs.surfaceContainerHighest).clickable { creating = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.CreateNewFolder, s.newFolder, Modifier.size(19.dp), tint = cs.primary) }
        }
    }
    if (creating) TextInputDialog(
        title = s.newFolder, label = s.folderName,
        onConfirm = { v -> creating = false; if (v.isNotBlank()) { FileMeta.addFolder(v); ScanSession.pickFolder(FileMeta.canonical(v)) } },
        onDismiss = { creating = false },
    )
}
