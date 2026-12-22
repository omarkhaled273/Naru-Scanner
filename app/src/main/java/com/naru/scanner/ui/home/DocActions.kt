package com.naru.scanner.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import com.naru.scanner.data.FileMeta
import com.naru.scanner.data.Library
import com.naru.scanner.data.Trash
import com.naru.scanner.data.Vault
import com.naru.scanner.pro.Pro
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.files.FolderDialog
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pdf.Thumbs
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.ui.common.TextInputDialog
import com.naru.scanner.ui.openTool
import com.naru.scanner.util.copyFileToUri
import com.naru.scanner.util.shareFiles
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** أوامر المستند (مشاركة، حفظ، تسمية، حذف، أدوات) + الحوارات بتاعتها. */
class DocActions(val nav: NavHostController, private val startExport: (File) -> Unit) {
    var renaming by mutableStateOf<File?>(null)
    var deleting by mutableStateOf<File?>(null)
    var deletingMany by mutableStateOf<List<File>?>(null)
    /** ملفات هتتنقل لفولدر. */
    var moving by mutableStateOf<List<File>?>(null)
    /** ملفات هتتنقل للخزنة. */
    var toVault by mutableStateOf<List<File>?>(null)

    fun export(f: File) = startExport(f)

    /** نقل للخزنة (Pro). */
    fun vault(files: List<File>) {
        if (!Pro.active) nav.navigate(Routes.PRO) else toVault = files
    }
}

@Composable
fun rememberDocActions(nav: NavHostController, onChanged: () -> Unit): DocActions {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    val pending = remember { ArrayList<File>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val f = pending.firstOrNull()
        pending.clear()
        if (uri != null && f != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.copyFileToUri(f, uri) }.isSuccess }
            ctx.toast(if (ok) s.savedToDevice else s.cantSave)
        }
    }
    val actions = remember(nav) {
        DocActions(nav) { f ->
            pending.clear()
            pending.add(f)
            launcher.launch(f.name)
        }
    }

    actions.renaming?.let { f ->
        TextInputDialog(
            title = s.rename,
            initial = stripPdf(f.name),
            label = s.docName,
            onConfirm = { name ->
                actions.renaming = null
                if (Library.rename(ctx, f, name) == null) ctx.toast(s.cantRename)
                Thumbs.invalidate()
                PublicFolder.syncAsync(ctx)
                onChanged()
            },
            onDismiss = { actions.renaming = null },
        )
    }
    actions.deleting?.let { f ->
        ConfirmDialog(
            title = s.deleteDocTitle,
            text = s.deleteDocBody(stripPdf(f.name)),
            confirm = s.delete,
            destructive = true,
            onConfirm = {
                actions.deleting = null
                if (Trash.put(ctx, f)) ctx.toast(s.movedToTrash)
                Thumbs.invalidate()
                PublicFolder.syncAsync(ctx)
                onChanged()
            },
            onDismiss = { actions.deleting = null },
        )
    }
    actions.deletingMany?.let { list ->
        ConfirmDialog(
            title = s.deleteManyTitle(list.size),
            text = s.deleteManyBody,
            confirm = s.delete,
            destructive = true,
            onConfirm = {
                actions.deletingMany = null
                list.forEach { Trash.put(ctx, it) }
                ctx.toast(s.movedToTrash)
                Thumbs.invalidate()
                PublicFolder.syncAsync(ctx)
                onChanged()
            },
            onDismiss = { actions.deletingMany = null },
        )
    }
    actions.moving?.let { list ->
        FolderDialog(
            current = list.map { FileMeta.folder(it.name) }.distinct().singleOrNull(),
            onPick = { folder ->
                actions.moving = null
                FileMeta.setFolder(list.map { it.name }, folder)
                ctx.toast(s.movedTo(folder ?: s.noFolder))
                onChanged()
            },
            onDismiss = { actions.moving = null },
        )
    }
    actions.toVault?.let { list ->
        LaunchedEffect(list) {
            // أول مرة: لازم رقم سري الأول
            if (!Vault.hasPin(ctx)) {
                ctx.toast(s.vaultNeedPin)
                actions.toVault = null
                nav.navigate(Routes.VAULT)
                return@LaunchedEffect
            }
            val n = withContext(Dispatchers.IO) { list.count { runCatching { Vault.add(ctx, it) }.getOrDefault(false) } }
            withContext(Dispatchers.Main) {
                Thumbs.invalidate()
                PublicFolder.syncAsync(ctx)
                ctx.toast(if (n > 0) s.vaultAdded(n) else s.vaultAddFail)
                actions.toVault = null
                onChanged()
            }
        }
        ProgressDialog(s.working, null)
    }
    return actions
}

@Composable
fun DocMenuButton(f: File, actions: DocActions, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, s.more, tint = tint) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuItem(s.share, Icons.Outlined.Share) { open = false; ctx.shareFiles(listOf(f)) }
            MenuItem(s.saveToDevice, Icons.Outlined.SaveAlt) { open = false; actions.export(f) }
            MenuItem(s.rename, Icons.Outlined.Edit) { open = false; actions.renaming = f }
            MenuItem(s.tSuggest, Icons.Outlined.AutoAwesome) { open = false; actions.nav.openTool(Tool.SUGGEST_NAME, f) }
            MenuItem(s.moveToFolder, Icons.Outlined.DriveFileMove) { open = false; actions.moving = listOf(f) }
            HorizontalDivider()
            MenuItem(s.tEdit, Icons.Outlined.Gesture) { open = false; actions.nav.openTool(Tool.EDIT, f) }
            MenuItem(s.tOrganize, Icons.Outlined.ViewModule) { open = false; actions.nav.openTool(Tool.ORGANIZE, f) }
            MenuItem(s.tText, Icons.Outlined.TextSnippet) { open = false; actions.nav.openTool(Tool.EXTRACT_TEXT, f) }
            HorizontalDivider()
            MenuItem(s.vMoveToVault, Icons.Outlined.Shield) { open = false; actions.vault(listOf(f)) }
            MenuItem(s.delete, Icons.Outlined.Delete, MaterialTheme.colorScheme.error) { open = false; actions.deleting = f }
        }
    }
}

@Composable
fun MenuItem(
    text: String,
    icon: ImageVector,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(text, color = tint) },
        leadingIcon = { Icon(icon, null, tint = tint) },
        onClick = onClick,
    )
}
