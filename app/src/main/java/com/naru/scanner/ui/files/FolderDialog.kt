package com.naru.scanner.ui.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.naru.scanner.data.FileMeta
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ui.common.TextInputDialog

/** اختيار فولدر (أو عمل واحد جديد). null = من غير فولدر. */
@Composable
fun FolderDialog(current: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val s = LocalStr.current
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        TextInputDialog(
            title = s.newFolder, label = s.folderName,
            onConfirm = { onPick(it.trim()) }, onDismiss = { creating = false },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.moveToFolder) },
        text = {
            Column {
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(FileMeta.folders()) { f -> Line(FileMeta.label(f), Icons.Outlined.Folder, f == current) { onPick(f) } }
                    item { Line(s.noFolder, Icons.Outlined.FolderOff, current == null) { onPick(null) } }
                }
                Line(s.newFolder, Icons.Outlined.CreateNewFolder, false, accent = true) { creating = true }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(s.cancel) } },
    )
}

@Composable
private fun Line(label: String, icon: ImageVector, selected: Boolean, accent: Boolean = false, onClick: () -> Unit) {
    val c = if (selected || accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c)
        Text(label, Modifier.weight(1f).padding(horizontal = 12.dp), color = c, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        if (selected) Icon(Icons.Outlined.Check, null, tint = c)
    }
}
