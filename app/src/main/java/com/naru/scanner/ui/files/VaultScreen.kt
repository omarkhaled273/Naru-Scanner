package com.naru.scanner.ui.files

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Outbox
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.data.Vault
import com.naru.scanner.data.VaultItem
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pdf.Thumbs
import com.naru.scanner.pro.Pro
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.ui.common.DocPicker
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.IconBadge
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.home.MenuItem
import com.naru.scanner.util.findActivity
import com.naru.scanner.util.formatDate
import com.naru.scanner.util.formatSize
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private var secureUsers = 0

/** يمنع تصوير الشاشة وظهور المحتوى في التطبيقات الأخيرة طول ما الشاشة دي مفتوحة. */
@Composable
fun SecureWindow(on: Boolean) {
    val w = LocalContext.current.findActivity()?.window
    DisposableEffect(on) {
        val used = on && Vault.secureScreen && w != null
        if (used) { secureUsers++; w!!.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        onDispose {
            if (used && --secureUsers <= 0) { secureUsers = 0; w!!.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        }
    }
}

@Composable
fun VaultScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    SecureWindow(true)
    var hasPin by remember { mutableStateOf(Vault.hasPin(ctx)) }
    var changing by remember { mutableStateOf(false) }

    when {
        !hasPin || (changing && Vault.unlocked) -> NewPin(
            onBack = { if (changing) changing = false else nav.popBackStack() },
        ) { pin ->
            // حساب بصمة الرقم السري تقيل شوية: برّه الـ main thread
            scope.launch(Dispatchers.Main) {
                withContext(Dispatchers.Default) { Vault.setPin(ctx, pin) }
                hasPin = true
                changing = false
                ctx.toast(s.saved)
            }
        }
        !Vault.unlocked -> EnterPin(nav)
        else -> VaultFiles(nav) { changing = true }
    }
}

@Composable
private fun NewPin(onBack: () -> Unit, onDone: (String) -> Unit) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    var first by remember { mutableStateOf<String?>(null) }
    PinPad(
        title = if (first == null) s.vaultCreate else s.vaultConfirm,
        body = s.vaultCreateBody, error = null, onBack = onBack, reset = first,
    ) { pin ->
        val f = first
        when {
            f == null -> first = pin
            f == pin -> onDone(pin)
            else -> { ctx.toast(s.vaultMismatch); first = null }
        }
    }
}

@Composable
private fun EnterPin(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    var wait by remember { mutableIntStateOf(Vault.waitSeconds(ctx)) }
    var wrong by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(wrong) {
        while (true) {
            wait = Vault.waitSeconds(ctx)
            if (wait <= 0) break
            delay(500)
        }
    }
    val km = remember { ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager }
    val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) Vault.unlockByDevice(ctx)
    }
    PinPad(
        title = s.vaultEnter, body = s.vaultFiles,
        error = if (wait > 0) s.vaultWait(wait) else if (wrong > 0) s.vaultWrong else null,
        onBack = { nav.popBackStack() }, reset = wrong, enabled = wait <= 0 && !busy,
        extra = if (!km.isDeviceSecure) null else ({
            TextButton(onClick = {
                @Suppress("DEPRECATION")
                val i = km.createConfirmDeviceCredentialIntent(s.tVault, s.vaultDeviceSub)
                if (i != null) runCatching { confirm.launch(i) }
            }) {
                Icon(Icons.Outlined.Fingerprint, null)
                HGap(8)
                Text(s.vaultDevice)
            }
        }),
    ) { pin ->
        busy = true
        scope.launch(Dispatchers.Main) {
            val ok = withContext(Dispatchers.Default) { Vault.tryPin(ctx, pin) }
            busy = false
            if (!ok) wrong++
        }
    }
}

/** لوحة أرقام. reset = أي تغيير فيه بيمسح المكتوب. */
@Composable
private fun PinPad(
    title: String, body: String, error: String?, onBack: () -> Unit, reset: Any?, enabled: Boolean = true,
    extra: (@Composable () -> Unit)? = null, onDone: (String) -> Unit,
) {
    val s = LocalStr.current
    var pin by remember(reset) { mutableStateOf("") }
    // شاشات قصيرة: لوحة الأرقام كلها لازم تبان من غير تمرير
    val small = LocalConfiguration.current.screenHeightDp < 720
    Scaffold(topBar = { NaruTopBar(title = s.tVault, onBack = onBack) }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            if (!small) IconBadge(Icons.Outlined.Shield, MaterialTheme.colorScheme.primary, 72)
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 8.dp).height(18.dp)) {
                    repeat(maxOf(4, pin.length)) { i ->
                        Box(
                            Modifier.size(16.dp).clip(CircleShape)
                                .background(if (i < pin.length) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .border(2.dp, if (i < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape),
                        )
                    }
                }
            }
            Text(error ?: " ", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf("123", "456", "789", "<0>").forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            row.forEach { c ->
                                val ok = pin.length in 4..8
                                val on = enabled && when (c) { '<' -> pin.isNotEmpty(); '>' -> ok; else -> pin.length < 8 }
                                Box(
                                    Modifier.size(if (small) 62.dp else 72.dp).clip(CircleShape)
                                        .background(
                                            when {
                                                c == '>' && on -> MaterialTheme.colorScheme.primary
                                                c == '<' || c == '>' -> Color.Transparent
                                                else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                        )
                                        .clickable(enabled = on) {
                                            when (c) {
                                                '<' -> pin = pin.dropLast(1)
                                                '>' -> onDone(pin)
                                                else -> pin += c
                                            }
                                        }
                                        .testTag("pin$c"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val tint = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                                    when (c) {
                                        '<' -> Icon(Icons.AutoMirrored.Outlined.Backspace, s.delete, tint = tint)
                                        '>' -> Icon(Icons.Outlined.Check, s.done, tint = if (on) MaterialTheme.colorScheme.onPrimary else tint, modifier = Modifier.size(30.dp))
                                        else -> Text("$c", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = tint)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            extra?.invoke()
        }
    }
}

@Composable
private fun VaultFiles(nav: NavHostController, onChangePin: () -> Unit) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<VaultItem?>(null) }
    val files by produceState<List<VaultItem>?>(null, refresh) { value = withContext(Dispatchers.IO) { Vault.list(ctx) } }

    fun work(block: suspend () -> Unit) {
        busy = true
        scope.launch(Dispatchers.Main) {
            runCatching { block() }.onFailure { ctx.toast(s.problemWith(it.message ?: "")) }
            busy = false
        }
    }

    BackHandler(enabled = picking) { picking = false }
    if (picking) {
        Scaffold(topBar = { NaruTopBar(title = s.vaultAdd, onBack = { picking = false }) }) { pad ->
            Box(Modifier.padding(pad)) {
                DocPicker(multi = true, hint = s.vaultEmptyBody, device = false, onPicked = { list ->
                    picking = false
                    work {
                        val n = withContext(Dispatchers.IO) { list.count { runCatching { Vault.add(ctx, it) }.getOrDefault(false) } }
                        Thumbs.invalidate()
                        PublicFolder.syncAsync(ctx)
                        ctx.toast(if (n > 0) s.vaultAdded(n) else s.vaultAddFail)
                        refresh++
                    }
                })
            }
        }
        return
    }

    Scaffold(
        topBar = {
            NaruTopBar(title = s.tVault, subtitle = s.vaultFiles, onBack = { nav.popBackStack() }) {
                IconButton(onClick = { Vault.lock(ctx) }) { Icon(Icons.Outlined.Lock, s.vaultLock) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, s.more) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        MenuItem(s.vaultChangePin, Icons.Outlined.Password) { menu = false; onChangePin() }
                    }
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (Pro.active) picking = true else nav.navigate(Routes.PRO) },
                icon = { Icon(Icons.Outlined.Add, null) }, text = { Text(s.vaultAdd, fontWeight = FontWeight.Bold) },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { pad ->
        val list = files
        when {
            list == null -> Box(Modifier.padding(pad))
            list.isEmpty() -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState(s.vaultEmpty, s.vaultEmptyBody) }
            else -> LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list, key = { it.id }) { v ->
                    var open by remember { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable { work { val f = withContext(Dispatchers.IO) { Vault.open(ctx, v) }; nav.navigate(Routes.viewer(f)) } }
                            .testTag("vault:" + v.name).padding(start = 14.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconBadge(Icons.Outlined.Lock, MaterialTheme.colorScheme.primary, 46)
                        HGap(12)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(stripPdf(v.name), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(formatSize(v.size) + "  •  " + formatDate(v.addedAt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box {
                            IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, s.more) }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                MenuItem(s.vaultOut, Icons.Outlined.Outbox) {
                                    open = false
                                    work {
                                        withContext(Dispatchers.IO) { Vault.takeOut(ctx, v) }
                                        PublicFolder.syncAsync(ctx)
                                        ctx.toast(s.restored)
                                        refresh++
                                    }
                                }
                                MenuItem(s.deleteForever, Icons.Outlined.DeleteForever, MaterialTheme.colorScheme.error) { open = false; deleting = v }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(4.dp)) }
            }
        }
    }
    if (busy) ProgressDialog(s.working, null)
    deleting?.let { v ->
        ConfirmDialog(
            title = s.deleteForever, text = s.deleteForeverBody(stripPdf(v.name)), confirm = s.deleteForever, destructive = true,
            onConfirm = { deleting = null; Vault.delete(ctx, v); refresh++ }, onDismiss = { deleting = null },
        )
    }
}
