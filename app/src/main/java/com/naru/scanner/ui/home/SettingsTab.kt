package com.naru.scanner.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.ui.platform.testTag
import com.naru.scanner.pro.Pro
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Tune
import com.naru.scanner.ads.Ads
import com.naru.scanner.ui.pro.findActivity
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.sp
import com.naru.scanner.fonts.FontRegistry
import com.naru.scanner.fonts.FontSpec
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Brightness4
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.scan.label
import com.naru.scanner.settings.DarkMode
import com.naru.scanner.settings.Lang
import com.naru.scanner.settings.Palette
import com.naru.scanner.settings.Prefs
import com.naru.scanner.settings.ScanFilter
import com.naru.scanner.ui.common.ChoiceChips
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.IconBadge
import com.naru.scanner.ui.common.LogoMark
import com.naru.scanner.ui.common.bouncyClick
import com.naru.scanner.ui.theme.spec

@Composable
fun SettingsTab(onPro: () -> Unit = {}, onPrivacy: () -> Unit = {}) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    var taps by remember { mutableStateOf(0) }
    var showTest by remember { mutableStateOf(Pro.testMode) }
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "1.0"
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                s.settings, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.statusBarsPadding().padding(top = 12.dp, start = 4.dp),
            )
        }
        item { ProCard(onPro) }
        item {
            SettingsCard(s.appearance, Icons.Outlined.Palette) {
                Text(s.themeColor, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    itemsIndexed(Palette.entries.toList()) { i, p ->
                        Swatch(p, s.paletteNames.getOrElse(i) { p.name }, Prefs.palette == p) { Prefs.palette = p }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Brightness4, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    HGap(6)
                    Text(s.mode, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Segmented(
                    listOf(DarkMode.SYSTEM to s.modeSystem, DarkMode.LIGHT to s.modeLight, DarkMode.DARK to s.modeDark),
                    Prefs.darkMode,
                ) { Prefs.darkMode = it }
            }
        }
        item {
            SettingsCard(s.language, Icons.Outlined.Language) {
                Segmented(
                    listOf(Lang.SYSTEM to s.langSystem, Lang.AR to "العربية", Lang.EN to "English"),
                    Prefs.lang,
                ) { Prefs.lang = it }
            }
        }
        item {
            SettingsCard(s.scanning, Icons.Outlined.CameraAlt) {
                Text(s.defaultFilter, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChoiceChips(ScanFilter.entries.map { it to it.label(s) }, Prefs.defaultFilter) { Prefs.defaultFilter = it }
                ToggleRow(s.autoCapture, s.autoCaptureSub, Prefs.autoCapture) { Prefs.autoCapture = it }
            }
        }
        item { FontsCard(onPro) }
        item {
            SettingsCard(s.storage, Icons.Outlined.Folder) {
                ToggleRow(s.saveFolder, s.saveFolderSub, Prefs.saveToFolder) {
                    Prefs.saveToFolder = it
                    if (it) PublicFolder.syncAsync(ctx)
                }
                Text(s.imagesFolderNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SettingsCard(s.about, Icons.Outlined.Info) {
                LinkRow(s.privacyPolicy, Icons.Outlined.PrivacyTip, onPrivacy)
                if (Ads.privacyOptionsRequired && !Pro.active) {
                    LinkRow(s.adPrivacy, Icons.Outlined.Tune) { ctx.findActivity()?.let { Ads.showPrivacyOptions(it) } }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                LogoMark(72)
                Text(s.appName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                Text(
                    "${s.version} $version", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // نسخة GitHub بس: 7 دوسات على رقم النسخة تظهر زرار تجربة Pro
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = Pro.canTest, indication = null, interactionSource = remember { MutableInteractionSource() }) {
                        taps++
                        if (taps >= 7) showTest = true
                    }.padding(4.dp),
                )
                if (showTest && Pro.canTest) {
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.testPro, style = MaterialTheme.typography.bodySmall)
                        HGap(8)
                        Switch(checked = Pro.testMode, onCheckedChange = { Pro.testMode = it; ctx.toast(if (it) s.testOn else s.testOff) })
                    }
                }
                Text(
                    s.madeWith, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** الخطوط: المدمجة + إضافة خطوط من الموبايل للنص والتوقيع. */
@Composable
private fun FontsCard(onPro: () -> Unit) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    var toDelete by remember { mutableStateOf<FontSpec?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val f = withContext(Dispatchers.IO) { runCatching { FontRegistry.import(ctx, uri) }.getOrNull() }
            ctx.toast(if (f == null) s.badFont else s.fontAdded)
        }
    }
    SettingsCard(s.fonts, Icons.Outlined.TextFields) {
        Text(s.fontsHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(FontRegistry.bundled, key = { it.id }) { f ->
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(if (f.arabic) "أبجد" else "Abc", fontFamily = FontRegistry.family(f.id), fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(f.label(s.ar), style = MaterialTheme.typography.labelSmall, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (FontRegistry.userFonts.isNotEmpty()) {
            Text(s.moreFonts, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FontRegistry.userFonts.forEach { f ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .padding(start = 14.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(s.fontSample, fontFamily = FontRegistry.family(f.id), fontSize = 20.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
                        Text(f.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { toDelete = f }) { Icon(Icons.Outlined.Delete, s.delete, tint = MaterialTheme.colorScheme.error) }
                }
            }
        }
        OutlinedButton(onClick = {
            if (!Pro.active) onPro() else importer.launch(arrayOf("font/ttf", "font/otf", "font/*", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/octet-stream"))
        }) {
            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
            HGap(6)
            Text(s.addFont)
        }
    }
    toDelete?.let { f ->
        ConfirmDialog(
            title = s.deleteFont, text = f.name, confirm = s.delete, destructive = true,
            onConfirm = { FontRegistry.delete(f); toDelete = null }, onDismiss = { toDelete = null },
        )
    }
}

@Composable
private fun LinkRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        HGap(10)
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** كارت Pro في الإعدادات. */
@Composable
private fun ProCard(onPro: () -> Unit) {
    val s = LocalStr.current
    val active = Pro.active
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)))
            .bouncyClick(onClick = onPro)
            .padding(18.dp)
            .testTag("proCard"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.WorkspacePremium, null, tint = Color.White)
        }
        HGap(12)
        Column(Modifier.weight(1f)) {
            Text(s.proTitle, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(if (active) s.youArePro else s.getProSub, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
        }
        HGap(8)
        Box(Modifier.size(32.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, s.getPro, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun SettingsCard(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, MaterialTheme.colorScheme.primary, 36)
            HGap(10)
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        content()
    }
}

@Composable
private fun Swatch(p: Palette, name: String, selected: Boolean, onClick: () -> Unit) {
    val sp = p.spec()
    val scale by animateFloatAsState(if (selected) 1.08f else 1f, label = "sw")
    Column(Modifier.width(64.dp).bouncyClick(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .scale(scale)
                .size(52.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(sp.seed, sp.accent)))
                .border(if (selected) 3.dp else 0.dp, if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Outlined.Check, null, tint = Color.White)
        }
        Text(
            name, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** اختيار من بدائل بشكل "مقسّم" حديث. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(4.dp),
    ) {
        options.forEach { (v, label) ->
            val sel = v == selected
            val bg by animateColorAsState(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, label = "seg")
            val fg by animateColorAsState(if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, label = "segf")
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(bg).bouncyClick { onSelect(v) }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
